# api 단독 확인

다른 앱 없이 `aircraft.state`에 직접 발행해 상태 복원과 `GET /api/v1/status`를 확인한다.

## 준비

```bash
# 저장소 최상단의 .env를 compose가 읽도록 지정한다
cd infra
docker compose --env-file ../.env up -d kafka
bash scripts/create-topics.sh
cd ..
./gradlew build
java -jar api/build/libs/api-0.0.1-SNAPSHOT.jar
```

## 준비 상태

```bash
curl -s localhost:8080/actuator/health/readiness   # {"status":"UP"}
```

`aircraft.state`를 처음 확인한 끝 오프셋까지 읽기 전에는 `DOWN`(HTTP 503)이다.

## 상태 반영

```bash
printf '%s\t%s\n' 71be98 '{"schema_version":1,"icao24":"71be98","lat":37.5,"lon":126.5,"ts_event_ms":1000,"ts_ingest_ms":1000,"source":"adsb_fi","first_seen_ms":1,"phase":"CRUISE","flags":[]}' |
  docker exec -i scope1090-kafka /opt/kafka/bin/kafka-console-producer.sh --bootstrap-server kafka:9092 \
    --topic aircraft.state --property parse.key=true
curl -s localhost:8080/api/v1/status
```

`ready`가 `true`이고 `count`, `stream_now_ms`, `last_state_elapsed_ms`가 나온다. `stream_now_ms`는 토픽에서 본 가장 큰 `ts_ingest_ms`라서 더 최신 데이터가 남아 있으면 1000보다 크다.

## tombstone

```bash
printf '71be98\tNULL\n' |
  docker exec -i scope1090-kafka /opt/kafka/bin/kafka-console-producer.sh --bootstrap-server kafka:9092 \
    --topic aircraft.state --property parse.key=true --property null.marker=NULL
curl -s localhost:8080/api/v1/status   # count가 1 줄어든다
```

## 메트릭

```bash
curl -s localhost:8080/actuator/prometheus | grep '^kafka_consumer_fetch_manager_records_lag_max'
```
