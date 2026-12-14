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
curl -s localhost:8082/actuator/prometheus | grep -E "^processor_(records_in|tombstones|store_size|dropped)"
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
- `processor_tombstones_total`: 발행한 tombstone 수
- `processor_store_size`: 주기 작업 때 센 `track-ctx` 키 수(태스크별 합)
