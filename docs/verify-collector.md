# collector 단독 확인

collector를 다른 앱 없이 확인하는 방법이다(CONVENTIONS 규칙 3). Kafka만 있으면 된다.

## 준비
```bash
# 저장소 최상단의 .env를 compose가 읽도록 지정한다(infra 폴더에서 실행할 때)
cd infra
docker compose --env-file ../.env up -d
bash scripts/create-topics.sh
cd ..
```

## 실행
```bash
./gradlew :collector:bootRun
```
- 정상이면 시작 로그 뒤로 조용하다(주기마다 출력하지 않고, 문제가 있을 때만 경고를 남긴다).
- 확인이 끝나면 `Ctrl+C`로 끈다. adsb.fi는 개인·비상업 용도이고 초당 1회 제한이 있으므로 켜 둔 채로 두지 않는다.

## 1. aircraft.raw에 메시지가 쌓이는지
```bash
MSYS_NO_PATHCONV=1 docker exec scope1090-kafka /opt/kafka/bin/kafka-console-consumer.sh \
  --bootstrap-server kafka:9092 --topic aircraft.raw --from-beginning --max-messages 3 \
  --property print.key=true --property print.headers=true
```
- 각 줄은 `키<탭>값`이다. 키는 `icao24`이고 값 안의 `icao24`와 같아야 한다.
- 값은 SPEC 6.1의 JSON이다(snake_case, 값이 없는 필드는 키가 빠짐, `source=adsb_fi`).
- 각 줄 앞에 헤더가 `emit_wall_ms:<13자리 epoch ms>,schema_version:1`로 붙는다. `emit_wall_ms`는 발행 시점 벽시계라 같은 레코드의 `ts_ingest_ms`보다 크거나 같다.
- 헤더가 `NO_HEADERS`로 나오면 헤더를 붙이는 변경(#55) 이전에 발행된 레코드다. 새로 발행되는 레코드로 확인한다.

확인 결과(2026-12-14):
```
71c546  {"schema_version":1,"icao24":"71c546","callsign":"ESR781","lat":33.971775,"lon":125.984917,"alt_baro_ft":34000,"gs_kt":402.0,"on_ground":false,"ts_event_ms":1797176735763,"ts_ingest_ms":1797176737507,"source":"adsb_fi","sig_type":"adsb_icao", ...}
```
(일부 필드 생략)

## 2. 지표
```bash
curl -s localhost:8081/actuator/prometheus | grep "^collector_"
```
10초쯤 간격으로 두 번 실행해서 `collector_reports_emitted_total`과 `collector_poll_duration_seconds_count`가 늘어나는지 본다.

확인 결과(2026-12-14, 약 7주기 간격으로 두 번 실행):

| 지표 | 첫 번째 | 두 번째 |
|---|---|---|
| `collector_poll_duration_seconds_count` | 6 | 13 |
| `collector_reports_emitted_total{source="adsb_fi"}` | 125 | 279 |
| `collector_dropped_total{reason="out_of_bbox"}` | 37 | 90 |
| `collector_poll_errors_total{source="adsb_fi"}` | 1 | 1 |

- 실패한 원이 없으면 `collector_poll_errors_total`은 나타나지 않는다. 429가 없으면 `collector_rate_limited_total`도 나타나지 않는다.
- 주기당 발행 건수는 시간대에 따라 다르다(새벽은 적다).

## 3. 자동 시험
```bash
./gradlew :collector:test
```
- 가짜 서버(JDK `HttpServer`)로 정상, 429(`Retry-After` 초/없음/너무 큼/날짜 형식), 오류 상태 코드, 읽기 타임아웃, 연결 실패를 확인한다.
- 한쪽 원 실패, 두 원 모두 실패, 원 0의 429, 원 1의 429, 잘못된 응답 형식을 확인한다.
- Kafka 없이 `KafkaTemplate`을 대신해서 발행 형식을 확인하고, 실제 프로듀서 설정으로 프로듀서가 만들어지는지 확인한다.

## 문제 해결
| 증상 | 원인과 해결 |
|---|---|
| `docker compose`가 `MYSQL_ROOT_PASSWORD`가 없다고 함 | `.env`가 최상단에 있어서 `infra/`에서 못 찾는다. `--env-file ../.env`로 지정한다. |
| Git Bash에서 `docker exec`가 `C:/Program Files/Git/opt/...`를 찾음 | `/` 경로를 변환한 것이다. 명령 앞에 `MSYS_NO_PATHCONV=1`을 붙인다. |
| `Failed to construct kafka producer`가 반복됨 | 프로듀서 설정 오류다. `delivery.timeout.ms`는 `linger.ms + request.timeout.ms` 이상이어야 한다(SPEC 7.2). |
| `Connection to node -1 ... could not be established` | Kafka 컨테이너가 떠 있는지, 주소가 `localhost:29092`인지 확인한다. |
| `circle N fetch failed` | 해당 원의 호출 실패(시간 초과, 네트워크). 가끔은 정상이고 반복되면 연결을 확인한다. |
| `circle N rate limited, wait ... ms` | 429를 받음. `Retry-After`(없으면 10초, 최대 60초) 동안 쉬고 다시 시작한다. |
