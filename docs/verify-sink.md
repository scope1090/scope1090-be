# sink 단독 확인

processor 없이 `aircraft.state`에 직접 발행해 sink-redis를 확인한다.

## 준비

```bash
# 저장소 최상단의 .env를 compose가 읽도록 지정한다
cd infra
docker compose --env-file ../.env up -d kafka redis
bash scripts/create-topics.sh
cd ..
./gradlew build
java -jar sink/build/libs/sink-0.0.1-SNAPSHOT.jar
```

다른 터미널에서 프로듀서를 연다. key와 값은 탭으로 구분하고, 값 `NULL`은 tombstone이다. Git Bash는 `MSYS_NO_PATHCONV=1`을 붙인다.

```bash
docker exec -i scope1090-kafka /opt/kafka/bin/kafka-console-producer.sh --bootstrap-server kafka:9092 \
  --topic aircraft.state --property parse.key=true --property null.marker=NULL
```

## 저장

```
71be99	{"schema_version":1,"icao24":"71be99","lat":37.5,"lon":126.5,"ts_event_ms":1000,"ts_ingest_ms":1000,"source":"adsb_fi","first_seen_ms":1,"phase":"CRUISE","flags":[]}
```

```bash
docker exec scope1090-redis redis-cli hget ac:71be99 ts_event_ms   # 1000
docker exec scope1090-redis redis-cli geopos geo:aircraft 71be99   # 126.5 37.5 부근
docker exec scope1090-redis redis-cli zscore seen:aircraft 71be99  # 1000
```

## 삭제

`71be99	NULL`을 발행하면 `exists ac:71be99`가 0이고 `geo`, `seen`에서도 빠진다.

## Redis 중단·복구

`docker stop scope1090-redis` → `ts_event_ms` 2000인 상태 발행 → 30초 뒤 `docker start scope1090-redis` → `hget ac:71be99 ts_event_ms`가 2000.

## DLQ

key `71be99`, 값 `{`를 발행한 뒤 확인한다.

```bash
docker exec scope1090-kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server kafka:9092 \
  --topic aircraft.dlq --from-beginning --timeout-ms 10000
```

`reason`이 `PARSE_ERROR`이고 `original_value`가 `{`인 봉투가 나온다.

## 메트릭

```bash
curl -s localhost:8083/actuator/prometheus | grep '^sink_'
```

## 확인 결과(2026-12-14)

- 저장: `ts_event_ms` 1000, `geopos` 126.5000 37.5000, `seen` 점수 1000
- 삭제: `exists` 0, `geo`·`seen` 점수 없음
- 중단·복구: `ts_event_ms` 2000, 로그에 파티션 회수 없음
- DLQ: `{"schema_version":1,"reason":"PARSE_ERROR","detail":"parse_error key=71be99","source_topic":"aircraft.state","source_partition":4,"source_offset":4,"original_value":"{",...}`, `parse_error` 메트릭 1
- 메트릭: `sink_batch_size`, `sink_write_latency_seconds`, `sink_write_errors_total`, `sink_records_total`, `sink_records_skipped_total` 노출

## sink-mysql

MySQL과 `sink/src/main/resources/application-local.yml`이 필요하다. 파일을 바꾸면 다시 빌드한다.

```bash
cd infra
docker compose --env-file ../.env up -d kafka redis mysql
bash scripts/create-topics.sh
cd ..
```

앱을 띄운 뒤 `aircraft.clean`에 발행한다.

```bash
docker exec -i scope1090-kafka /opt/kafka/bin/kafka-console-producer.sh --bootstrap-server kafka:9092 \
  --topic aircraft.clean --property parse.key=true
```

```
71be99	{"schema_version":1,"icao24":"71be99","lat":37.5,"lon":126.5,"ts_event_ms":1797206401000,"ts_ingest_ms":1797206401000,"source":"adsb_fi","first_seen_ms":1,"phase":"CRUISE","flags":[],"late":false}
```

같은 줄을 두 번 발행해도 1행이다.

```bash
docker exec scope1090-mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot scope1090_data \
  -e "SELECT icao24, ts_event_ms, lat, lon, late FROM track_points WHERE icao24=\"71be99\""'
```

key `71be99`, 값 `{`를 발행하면 위의 DLQ 확인에서 `source_topic`이 `aircraft.clean`인 `PARSE_ERROR` 봉투가 나온다. 메트릭은 `sink="mysql"` 태그로 확인한다.
