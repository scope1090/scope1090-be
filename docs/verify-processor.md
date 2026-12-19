# processor 단독 확인

collector, sink 없이 `aircraft.raw`에 직접 발행해 processor를 확인한다.

## 준비

```bash
cd infra
docker compose --env-file ../.env up -d kafka
bash scripts/create-topics.sh
cd ..
./gradlew :processor:bootRun
```

- 로그에 `State transition from REBALANCING to RUNNING`이 나오면 준비가 끝난 것이다.
- 호스트에서 Kafka는 `localhost:29092`로 접속한다(`KAFKA_BOOTSTRAP_SERVERS`로 바꿀 수 있다). actuator는 8082 포트다.
- 이미 `aircraft.raw`에 데이터가 있으면 processor가 처음부터 읽는다. 아래 메트릭의 기준값을 먼저 확인한다.

```bash
curl -s localhost:8082/actuator/health                 # {"status":"UP",...}
curl -s localhost:8082/actuator/prometheus | grep -E "^processor_(records_in|tombstones|store_size|dropped|duplicates|late)"
```

Windows Git Bash에서 `docker exec`에 `/opt/...` 경로를 쓸 때는 명령 앞에 `MSYS_NO_PATHCONV=1`을 붙인다. 붙이지 않으면 경로가 `C:/Program Files/Git/opt/...`로 바뀌어 `no such file or directory`가 난다.

다른 터미널에서 프로듀서를 연다. key와 값은 `|`로 구분한다(값 안에 `:`가 있어 구분자를 바꿨다).

```bash
MSYS_NO_PATHCONV=1 docker exec -i scope1090-kafka /opt/kafka/bin/kafka-console-producer.sh \
  --bootstrap-server kafka:9092 --topic aircraft.raw \
  --property parse.key=true --property key.separator='|'
```

## 정상 레코드

```
a1b2c3|{"schema_version":1,"icao24":"a1b2c3","callsign":"TEST01","lat":37.5,"lon":127.0,"alt_baro_ft":30000,"gs_kt":450.0,"vrate_fpm":0,"on_ground":false,"ts_event_ms":1797262466638,"ts_ingest_ms":1797262467638,"source":"adsb_fi","sig_type":"adsb_icao"}
```

```bash
MSYS_NO_PATHCONV=1 docker exec scope1090-kafka /opt/kafka/bin/kafka-console-consumer.sh \
  --bootstrap-server kafka:9092 --topic aircraft.clean \
  --from-beginning --timeout-ms 5000
MSYS_NO_PATHCONV=1 docker exec scope1090-kafka /opt/kafka/bin/kafka-console-consumer.sh \
  --bootstrap-server kafka:9092 --topic aircraft.state \
  --from-beginning --property print.key=true --property print.headers=true --timeout-ms 5000
```

`clean`과 `state`에 `a1b2c3`가 한 건씩 나온다. 값에 `first_seen_ms`, `phase`, `flags`가 채워진다. 메트릭 `processor_records_in_total`이 1 늘어난다.

## 잘못된 레코드와 DLQ

`aircraft.dlq`로 가는 경우를 확인한다. 두 레코드 모두 `clean`, `state`에는 나오지 않는다.

파싱 오류: 값이 JSON이 아니다.

```
c0ffee|{
```

범위 오류: `lat`가 범위를 벗어난다.

```
b00001|{"schema_version":1,"icao24":"b00001","callsign":"BAD01","lat":123.4,"lon":127.0,"alt_baro_ft":30000,"gs_kt":450.0,"vrate_fpm":0,"on_ground":false,"ts_event_ms":1797262466638,"ts_ingest_ms":1797262467638,"source":"adsb_fi","sig_type":"adsb_icao"}
```

```bash
MSYS_NO_PATHCONV=1 docker exec scope1090-kafka /opt/kafka/bin/kafka-console-consumer.sh \
  --bootstrap-server kafka:9092 --topic aircraft.dlq \
  --from-beginning --timeout-ms 10000
```

- 첫 번째는 `reason`이 `PARSE_ERROR`이고 원본 값이 그대로 보존된다.
- 두 번째는 `reason`이 `LAT_LON_RANGE`이고 `detail`에 `lat=123.4 lon=127.0`이 들어간다.

## 메트릭

```bash
curl -s localhost:8082/actuator/prometheus | grep -E "^processor_(records_in|tombstones|store_size|dropped)"
```

- `processor_records_in_total`: 처리한 입력 건수(정상과 DLQ행 모두)
- `processor_dropped_total{reason}`: 사유별 DLQ 건수. 입력 = clean 건수 + DLQ 건수
- `processor_duplicates_total`: 직전과 같은 `ts_event_ms`라 출력 없이 버린 중복 점 수
- `processor_late_total{outcome}`: 순서가 뒤바뀐 점 수. `clean`은 `late=true`로 clean만 발행한 점, `too_late`는 한도(`lateness.max-ms`)를 넘어 DLQ(`TOO_LATE`)로 간 점
- `processor_tombstones_total`: 발행한 tombstone 수
- `processor_store_size`: 주기 작업 때 센 `track-ctx` 키 수(태스크별 합)

## tombstone과 ctx 정리

주기 작업은 **stream time**(입력 레코드의 `ts_ingest_ms`)으로 돈다. 벽시계가 아니라서 실제로 10분, 30분을 기다릴 필요가 없다. 대신 새 레코드가 들어와야 시간이 진행하고, stream time은 **파티션별**로 진행한다.

기본 설정(SPEC 9.3.9)은 마지막 갱신 후 `stale.tombstone-ms` 10분에 tombstone 발행, `ctx.retention-ms` 30분에 ctx 삭제다. 위 "정상 레코드"의 `a1b2c3`(`ts_ingest_ms` 1797262467638)를 대상으로 쓴다.

시간을 앞당기려면 **잘못된 레코드**를 쓴다. `lat`가 범위를 벗어나면 DLQ로 가므로 ctx와 `state`에 영향이 없고, `ts_ingest_ms`만으로 stream time이 진행한다. 모든 파티션(12개)에 도달하도록 키를 40개 쓴다.

### 10분 뒤: tombstone 발행

`a1b2c3`보다 11분 뒤(`+11*60000`)인 레코드를 넣는다.

```bash
T=$((1797262467638 + 11*60000))
E=$((T-1000))
for i in $(seq 1 40); do
  k=$(printf 'b%05x' $i)
  echo "$k|{\"schema_version\":1,\"icao24\":\"$k\",\"callsign\":\"ADV$i\",\"lat\":123.4,\"lon\":127.0,\"alt_baro_ft\":30000,\"gs_kt\":450.0,\"vrate_fpm\":0,\"on_ground\":false,\"ts_event_ms\":$E,\"ts_ingest_ms\":$T,\"source\":\"adsb_fi\",\"sig_type\":\"adsb_icao\"}"
done | MSYS_NO_PATHCONV=1 docker exec -i scope1090-kafka /opt/kafka/bin/kafka-console-producer.sh \
  --bootstrap-server kafka:9092 --topic aircraft.raw \
  --property parse.key=true --property key.separator='|'
```

메트릭을 확인한다.

```bash
curl -s localhost:8082/actuator/prometheus | grep -E "^processor_(records_in|tombstones|store_size)"
```

`processor_tombstones_total`이 늘고, `processor_store_size`는 tombstone만 나가고 ctx가 남은 키 수만큼이다(`a1b2c3`만 있었다면 1).

`state` 토픽에서 tombstone만 걸러 본다. 일반 레코드는 헤더가 `NO_HEADERS`로, tombstone은 헤더 `schema_version:1`에 값 `null`로 찍힌다.

```bash
MSYS_NO_PATHCONV=1 docker exec scope1090-kafka /opt/kafka/bin/kafka-console-consumer.sh \
  --bootstrap-server kafka:9092 --topic aircraft.state \
  --from-beginning --property print.key=true --property print.headers=true \
  --timeout-ms 5000 2>/dev/null | grep -P "^schema_version:1\t"
```

`schema_version:1	a1b2c3	null`이 나온다. 같은 키가 두 번 나오지 않아야 한다.

```bash
... | cut -f2 | sort | uniq -d     # 출력이 없어야 한다
```

### 30분 뒤: ctx 삭제

`a1b2c3`보다 31분 뒤인 레코드를 넣는다. 키는 겹치지 않게 다른 범위를 쓴다.

```bash
T=$((1797262467638 + 31*60000))
E=$((T-1000))
for i in $(seq 41 80); do
  k=$(printf 'b%05x' $i)
  echo "$k|{\"schema_version\":1,\"icao24\":\"$k\",\"callsign\":\"ADV$i\",\"lat\":123.4,\"lon\":127.0,\"alt_baro_ft\":30000,\"gs_kt\":450.0,\"vrate_fpm\":0,\"on_ground\":false,\"ts_event_ms\":$E,\"ts_ingest_ms\":$T,\"source\":\"adsb_fi\",\"sig_type\":\"adsb_icao\"}"
done | MSYS_NO_PATHCONV=1 docker exec -i scope1090-kafka /opt/kafka/bin/kafka-console-producer.sh \
  --bootstrap-server kafka:9092 --topic aircraft.raw \
  --property parse.key=true --property key.separator='|'
```

```bash
curl -s localhost:8082/actuator/prometheus | grep -E "^processor_(records_in|tombstones|store_size)"
```

`processor_store_size`가 0이 되고 `processor_tombstones_total`은 그대로다. ctx만 지우고 tombstone은 추가로 나가지 않는다.

### 주의

- `raw`나 `state`에 기존 데이터가 있으면 그 키들도 같이 정리되어 tombstone과 `store_size` 값이 예상보다 크다. 값이 어긋나면 기준 메트릭을 먼저 기록해 두고 증가분으로 비교한다.
- 입력이 들어오지 않는 파티션의 ctx는 정리되지 않는다(stream time이 진행하지 않는다).
- stream time은 파티션별로 진행하고 되돌아가지 않는다. 이미 앞당긴 파티션에는 이전에 넣은 값보다 작거나 같은 `ts_ingest_ms`를 넣어도 시간이 진행하지 않으므로, 키를 바꿔도 다시 시험할 수 없다.
- 재시험하려면 `ts_ingest_ms`를 **이전에 넣은 최댓값보다 뒤로** 잡는다. 위 절차의 기준값 `1797262467638`을 그보다 큰 값(예: 이전 30분 뒤 값인 `1797262467638 + 31*60000`보다 큰 값)으로 바꾸고, 정상 레코드를 새로 투입해 기준 시각으로 삼은 뒤 같은 순서로 +11분, +31분을 넣는다.

## 확인 결과(2026-12-15)

`aircraft.raw`, `aircraft.state`에 이전 실험 데이터가 남아 있던 환경에서 확인했다. 기준 메트릭은 `records_in` 0, `tombstones` 14, `store_size` 26이었다(재기동 직후 주기 작업이 먼저 돌았다. 원인은 파티션별 stream time 복원으로 추정하며 확인하지 않았다).

- 기동: health `UP`, `RUNNING` 전환 확인
- 10분 뒤: 잘못된 레코드 40건 투입 후 `records_in` 40, `processor_dropped_total{reason="LAT_LON_RANGE"}` 40, `tombstones` 35, `store_size` 1
- tombstone: `state` 토픽에서 35줄(값 `null`, 헤더 `schema_version:1`), 중복 키 없음, `a1b2c3` 포함
- 30분 뒤: 레코드 40건 추가 후 `records_in` 80, `LAT_LON_RANGE` 80, `tombstones` 35(추가 발행 없음), `store_size` 0
- DLQ: `aircraft.dlq` 82줄(이전 실험 2건 + 이번 80건)
- 이번에 하지 않은 것: 30분 뒤 이후 `state` 토픽 재조회, DLQ 내용 조회
