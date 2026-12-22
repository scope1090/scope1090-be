# api 단독 확인

다른 앱 없이 `aircraft.state`에 직접 발행해 상태 복원과 `GET /api/v1/status`를, Redis에 직접 저장해 `GET /api/v1/aircraft`와 `GET /api/v1/aircraft/{icao24}`를 확인한다.

## 준비

```bash
# 저장소 최상단의 .env를 compose가 읽도록 지정한다
cd infra
docker compose --env-file ../.env up -d kafka redis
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

## 항공기 상세

위에서 발행한 71be98을 sink 대신 Redis에 직접 저장한다. `aircraft.state`에 상태가 하나도 없으면 `stream_now_ms`가 없어 503 `NOT_READY`가 나온다.

```bash
docker exec scope1090-redis redis-cli HSET ac:71be98 schema_version 1 icao24 71be98 lat 37.5 lon 126.5 \
  ts_event_ms 1000 ts_ingest_ms 1000 source adsb_fi first_seen_ms 1 phase CRUISE flags ""
curl -s localhost:8080/api/v1/aircraft/71be98   # 200, age_sec, stale, quality 포함
curl -s localhost:8080/api/v1/aircraft/71BE98   # 400 INVALID_PARAMETER
docker exec scope1090-redis redis-cli DEL ac:71be98
curl -s localhost:8080/api/v1/aircraft/71be98   # 404 NOT_FOUND
```

## 영역 내 항공기

`aircraft.state`에 상태가 하나 이상 있어야 한다(위 "상태 반영"). 71be98을 조회 인덱스까지 저장하고, 71be97은 `lat` 없이 저장해 깨진 상태로 둔다.

```bash
docker exec scope1090-redis redis-cli HSET ac:71be98 schema_version 1 icao24 71be98 lat 37.5 lon 126.5 \
  ts_event_ms 1000 ts_ingest_ms 1000 source adsb_fi first_seen_ms 1 phase CRUISE flags ""
docker exec scope1090-redis redis-cli GEOADD geo:aircraft 126.5 37.5 71be98
docker exec scope1090-redis redis-cli HSET ac:71be97 schema_version 1 icao24 71be97 lon 131.5 \
  ts_event_ms 1000 ts_ingest_ms 1000 source adsb_fi first_seen_ms 1 phase CRUISE flags ""
docker exec scope1090-redis redis-cli GEOADD geo:aircraft 131.5 38.5 71be97

q='localhost:8080/api/v1/aircraft'
curl -s "$q?min_lat=33&min_lon=124&max_lat=39&max_lon=132"                  # 200, count>0, 71be97은 빠지고 error 로그
curl -s "$q?min_lat=38.49&min_lon=131.49&max_lat=38.51&max_lon=131.51"      # 500 INTERNAL_ERROR (읽은 상태가 전부 깨짐)
curl -s "$q?min_lat=33&min_lon=124&max_lat=39&max_lon=132&min_alt_ft=0"     # 200, 고도가 없는 71be98 제외
curl -s "$q?min_lat=39&min_lon=124&max_lat=33&max_lon=132"                  # 400 INVALID_BBOX
curl -s "$q?min_lat=33&min_lon=124&max_lat=39"                              # 400 INVALID_PARAMETER

docker exec scope1090-redis redis-cli DEL ac:71be98 ac:71be97
docker exec scope1090-redis redis-cli ZREM geo:aircraft 71be98 71be97
```

## tombstone

```bash
printf '71be98\tNULL\n' |
  docker exec -i scope1090-kafka /opt/kafka/bin/kafka-console-producer.sh --bootstrap-server kafka:9092 \
    --topic aircraft.state --property parse.key=true --property null.marker=NULL
curl -s localhost:8080/api/v1/status   # count가 1 줄어든다
```

## WebSocket

`aircraft.state`에 상태를 발행한 뒤(위 "상태 반영") 준비가 되면 구독한다. 브라우저 대신 Node 22 이상의 내장 `WebSocket`으로 확인한다.

```bash
node -e '
const ws = new WebSocket("ws://127.0.0.1:8080/ws/aircraft");
ws.onmessage = (e) => console.log(e.data);
ws.onopen = () => {
  ws.send(JSON.stringify({type:"subscribe",bbox:{min_lat:33,min_lon:124,max_lat:39,max_lon:132}}));
  ws.send(JSON.stringify({type:"ping"}));
};
setTimeout(() => ws.close(), 10000);'
```

- `snapshot`(`seq` 1)과 `pong`이 오고, 10초 안에 위 "상태 반영"·"tombstone"을 실행하면 1초 이내에 `delta`(`upsert`, `remove`)가 온다. 변경이 없으면 `delta`는 오지 않는다.
- `bbox`의 `min_lat`을 99로 바꾸면 `error` `INVALID_BBOX`, `max_results`를 5000으로 바꾸면 `error` `INVALID_PARAMETER`이고 기존 구독은 유지된다.
- 준비 전(`/actuator/health/readiness`가 DOWN)에는 `error` `NOT_READY`다.
- 느린 클라이언트로 종료된 세션 수: `curl -s localhost:8080/actuator/prometheus | grep api_ws_slow_closed_total`
- 지표: `curl -s localhost:8080/actuator/prometheus | grep -E '^api_(ws_sessions|aircraft_tracked|e2e_latency_seconds)'`
  - `api_ws_sessions`는 열린 세션 수, `api_aircraft_tracked`는 인덱스의 항공기 수다.
  - `api_e2e_latency_seconds`는 `emit_wall_ms` 헤더가 있는 상태가 `delta`로 나갈 때 기록된다. 헤더를 붙여 발행하려면 콘솔 프로듀서에 `--property parse.headers=true`를 주고 `emit_wall_ms:<epoch ms>`<TAB>키<TAB>값 형식으로 보낸다. Git Bash에서는 `MSYS_NO_PATHCONV=1`이 필요하다.
- `scope1090-fe`: `SCOPE_API_TARGET=http://127.0.0.1:8080 npm run dev` 후 `localhost:5173`에서 상태 표시줄이 "실시간"이고 "표시 N대"가 나온다.

## 항적

`track_points`에 점이 있어야 하고 `api/src/main/resources/application-local.yml`에 `api.mysql.url`, `username`, `password`가 필요하다(커밋하지 않는 파일, 형식은 sink와 같다). 파일을 바꾸면 다시 빌드한다. MySQL이 없어도 다른 API는 동작한다.

```bash
docker exec scope1090-mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot -N scope1090_data \
  -e "SELECT icao24, MIN(ts_event_ms), MAX(ts_event_ms), COUNT(*) FROM track_points GROUP BY icao24 ORDER BY 4 DESC LIMIT 1"'
curl -s "localhost:8080/api/v1/aircraft/c038a7/track?from_ms=<최소>&to_ms=<최대>&max_points=20"
curl -s "localhost:8080/api/v1/aircraft/c038a7/track?from_ms=<최소>&to_ms=<최대>&simplify=false"
curl -s "localhost:8080/api/v1/aircraft/c038a7/track?from_ms=0&to_ms=999999999999"   # 400 INVALID_PARAMETER, details.param=from_ms
```

- `original_count`는 DB의 점 수, `segments`의 점 수 합은 `max_points` 이하이고 `simplified`가 `true`다. `simplify=false`이면 전부 나온다.
- 시각을 생략하면 `to_ms`는 `stream_now_ms`, `from_ms`는 `to_ms`의 6시간 전이다. 이때 준비 전이면 503 `NOT_READY`다.
- MySQL을 멈추면 503 `UPSTREAM_UNAVAILABLE`이다.
## 검색

```bash
curl -s "localhost:8080/api/v1/aircraft/search?q=kal"    # 콜사인 접두 일치(대소문자 무시)
curl -s "localhost:8080/api/v1/aircraft/search?q=71c5"   # icao24 접두 일치
curl -s "localhost:8080/api/v1/aircraft/search?q=a"      # 400 INVALID_PARAMETER (q는 2~8자)
```

`aircraft`에 `AircraftView`가 icao24 순으로 최대 20건 나오고 `count`, `stream_now_ms`가 함께 온다. 준비 전에는 503 `NOT_READY`다.

## 메트릭

```bash
curl -s localhost:8080/actuator/prometheus | grep '^kafka_consumer_fetch_manager_records_lag_max'
```

## 이벤트

`flight_events`에 이벤트가 있어야 하고 `api.mysql.*` 설정은 항적과 같다.

```bash
curl -s "localhost:8080/api/v1/events?limit=5"
curl -s "localhost:8080/api/v1/events?type=TAKEOFF&airport=RKSI"
curl -s "localhost:8080/api/v1/events?icao24=71be12&from_ms=<시작>&to_ms=<끝>"
curl -s "localhost:8080/api/v1/events?type=takeoff"      # 400 INVALID_PARAMETER, details.param=type
```

- 조건은 모두 선택이고 AND로 합친다. `ts_event_ms` 최신순이며 `limit`은 기본 100, 최대 1000이다. 시각을 주지 않으면 기간 제한 없이 최신부터 나온다.
- 응답은 `stream_now_ms`, `count`, `events`다. 이벤트가 없으면 `events`가 빈 배열인 200이고, 준비 전에는 503 `NOT_READY`다.
- MySQL을 멈추면 503 `UPSTREAM_UNAVAILABLE`이다.

## 공항 교통 현황

공항 목록 파일 `infra/data/airports.csv`가 있어야 하고(경로는 `api.static.airports-csv`), 이벤트는 `flight_events`에 있어야 한다. 파일이 없으면 이 API만 503 `UPSTREAM_UNAVAILABLE`이고 다른 API는 동작한다.

```bash
curl -s "localhost:8080/api/v1/airports/RKSI/traffic"
curl -s "localhost:8080/api/v1/airports/RKSI/traffic?window_min=1440"
curl -s "localhost:8080/api/v1/airports/RKXX/traffic"        # 404 NOT_FOUND
curl -s "localhost:8080/api/v1/airports/rksi/traffic"        # 400 INVALID_PARAMETER, details.param=icao
curl -s "localhost:8080/api/v1/airports/RKSI/traffic?window_min=0"   # 400, details.param=window_min
```

- `aircraft`는 공항 중심 반경 `api.geofence.enter-km`(15) 안의 현재 항공기로, 가까운 순이다. 고도는 보지 않는다.
- `events`는 `stream_now_ms - window_min` 이후의 `TAKEOFF`, `LANDING`이고 최신순이다. 종류마다 최대 1000건까지 조회한다.
- `counts`는 구역 내 항공기 수와 창 안의 이륙, 착륙 건수다. 준비 전에는 503 `NOT_READY`다.

## 회원가입과 로그인

`scope1090_auth.users` 테이블이 있어야 하고(`infra/mysql/init/01_schema.sql`), `application-local.yml`의 `api.mysql.*`는 항적 확인과 같다. 토큰 서명 키는 환경변수 `JWT_SECRET`(32바이트 이상)으로 준다.

```bash
read -rs JWT_SECRET && export JWT_SECRET
java -jar api/build/libs/api-0.0.1-SNAPSHOT.jar

curl -s -X POST localhost:8080/api/v1/auth/signup -H 'Content-Type: application/json' \
  -d '{"email":"a@example.com","password":"correct-horse-1","display_name":"이름"}'   # 201
curl -s -X POST localhost:8080/api/v1/auth/login -H 'Content-Type: application/json' \
  -d '{"email":"a@example.com","password":"correct-horse-1"}'                          # access_token, expires_in=900
curl -s localhost:8080/api/v1/me -H "Authorization: Bearer <access_token>"             # 내 정보
curl -s -o /dev/null -w '%{http_code}\n' localhost:8080/api/v1/me                       # 401 UNAUTHORIZED
```

- 같은 이메일로 다시 가입하면 409 `EMAIL_ALREADY_EXISTS`, 10자 미만 비밀번호는 400 `INVALID_PARAMETER`(`details.param=password`)다.
- 계정이 없든 비밀번호가 틀리든 로그인 실패는 401 `INVALID_CREDENTIALS`로 같다.
- 같은 IP와 이메일로 로그인을 한도(기본 분당 5회)보다 많이 시도하면 올바른 비밀번호도 429 `RATE_LIMITED`다. 한도를 낮춰 확인하려면 `--auth.login-limit-per-minute=3`으로 실행한다.

```bash
for i in 1 2 3 4; do
  curl -s -o /dev/null -w '%{http_code}\n' -X POST localhost:8080/api/v1/auth/login -H 'Content-Type: application/json' \
    -d '{"email":"a@example.com","password":"wrong-password-1"}'
done   # 401, 401, 401, 429
```

- `JWT_SECRET`이 없거나 32바이트 미만이면 api가 기동하지 않는다. 오류 메시지에 비밀키 값은 나오지 않는다.
- 접근 정책은 아래 "역할별 접근" 섹션을 본다.

## 토큰 갱신과 로그아웃

```bash
curl -s -X POST localhost:8080/api/v1/auth/login -H 'Content-Type: application/json' \
  -d '{"email":"a@example.com","password":"correct-horse-1"}'    # access_token, refresh_token, expires_in
curl -s -X POST localhost:8080/api/v1/auth/refresh -H 'Content-Type: application/json' \
  -d '{"refresh_token":"<refresh_token>"}'                       # 새 access_token, refresh_token
curl -s -X POST localhost:8080/api/v1/auth/refresh -H 'Content-Type: application/json' \
  -d '{"refresh_token":"<이미 쓴 refresh_token>"}'                # 401 INVALID_REFRESH_TOKEN, 같은 세션의 토큰 전부 폐기
curl -s -o /dev/null -w '%{http_code}\n' -X POST localhost:8080/api/v1/auth/logout \
  -H 'Content-Type: application/json' -d '{"refresh_token":"<refresh_token>"}'   # 204
```

- 갱신할 때마다 리프레시 토큰이 바뀐다. 이전 토큰은 한 번만 쓸 수 있다.
- 없는 토큰, 만료, 폐기, 재사용은 모두 같은 401 `INVALID_REFRESH_TOKEN` 응답이다.
- 로그아웃은 없는 토큰이어도 204다. 같은 로그인 세션의 토큰만 폐기되고 다른 기기의 세션은 유지된다.

## 회원 정보 수정과 탈퇴

로그인해서 받은 `access_token`을 쓴다.

```bash
curl -s -X PATCH localhost:8080/api/v1/me -H "Authorization: Bearer <access_token>" \
  -H 'Content-Type: application/json' -d '{"display_name":"새 이름"}'      # 200, display_name이 바뀐 사용자 객체
curl -s -o /dev/null -w '%{http_code}\n' -X PATCH localhost:8080/api/v1/me -H "Authorization: Bearer <access_token>" \
  -H 'Content-Type: application/json' -d '{"display_name":"   "}'         # 400 INVALID_PARAMETER (details.param=display_name)
curl -s -o /dev/null -w '%{http_code}\n' -X DELETE localhost:8080/api/v1/me -H "Authorization: Bearer <access_token>" \
  -H 'Content-Type: application/json' -d '{"password":"wrong-password-1"}'   # 401 INVALID_CREDENTIALS
curl -s -o /dev/null -w '%{http_code}\n' -X DELETE localhost:8080/api/v1/me -H "Authorization: Bearer <access_token>" \
  -H 'Content-Type: application/json' -d '{"password":"correct-horse-1"}'    # 204
mysql -u scope1090 -p -e "SELECT COUNT(*) FROM scope1090_auth.users WHERE email='a@example.com'"   # 0
```

- 요청에 `email`이나 `role`을 넣어도 반영되지 않는다. 응답과 DB의 값이 그대로다.
- 탈퇴하면 `refresh_tokens`, `agent_usage`도 함께 지워진다.
- 탈퇴한 뒤에는 같은 이메일 로그인 401 `INVALID_CREDENTIALS`, 이전 리프레시 토큰 401 `INVALID_REFRESH_TOKEN`, 이전 액세스 토큰으로 `/me` 401 `UNAUTHORIZED`이고, 같은 이메일로 다시 가입하면 201이다.
- 탈퇴 요청은 로그인과 같은 시도 제한(같은 IP와 이메일, 기본 분당 5회)에 들어간다. 한도를 넘으면 올바른 비밀번호도 429 `RATE_LIMITED`이고 계정은 남는다. 한도를 낮춰 확인하려면 `--auth.login-limit-per-minute=3`으로 실행한다. 탈퇴 시도가 같은 한도를 쓰므로 같은 IP에서 그 이메일로 로그인하는 것도 1분간 429가 된다.

## 관심 항공기

로그인한 회원 두 명(A, B)의 `access_token`을 쓴다.

```bash
curl -s -X POST localhost:8080/api/v1/watch-items -H "Authorization: Bearer <A access_token>" \
  -H 'Content-Type: application/json' -d '{"icao24":"71BE1C","memo":"자주 지나감"}'   # 201, icao24는 71be1c로 정규화
curl -s -o /dev/null -w '%{http_code}\n' -X POST localhost:8080/api/v1/watch-items -H "Authorization: Bearer <A access_token>" \
  -H 'Content-Type: application/json' -d '{"icao24":"71be1c"}'                          # 409 ALREADY_WATCHED
curl -s -o /dev/null -w '%{http_code}\n' -X POST localhost:8080/api/v1/watch-items -H "Authorization: Bearer <A access_token>" \
  -H 'Content-Type: application/json' -d '{"icao24":"zzzzzz"}'                          # 400 INVALID_PARAMETER
curl -s "localhost:8080/api/v1/watch-items" -H "Authorization: Bearer <B access_token>"   # A의 항목이 보이고 memo 키는 없다
curl -s "localhost:8080/api/v1/watch-items?mine=true" -H "Authorization: Bearer <A access_token>"   # A의 항목만, memo 포함, mine=true
curl -s localhost:8080/api/v1/watch-items/<id> -H "Authorization: Bearer <A access_token>"           # 상세
curl -s -X PATCH localhost:8080/api/v1/watch-items/<id> -H "Authorization: Bearer <A access_token>" \
  -H 'Content-Type: application/json' -d '{"memo":"수정한 메모"}'                       # 200
curl -s -o /dev/null -w '%{http_code}\n' -X PATCH localhost:8080/api/v1/watch-items/<id> -H "Authorization: Bearer <B access_token>" \
  -H 'Content-Type: application/json' -d '{"memo":"x"}'                                 # 403 FORBIDDEN
curl -s -o /dev/null -w '%{http_code}\n' -X DELETE localhost:8080/api/v1/watch-items/<id> -H "Authorization: Bearer <B access_token>"   # 403 FORBIDDEN
curl -s -o /dev/null -w '%{http_code}\n' -X DELETE localhost:8080/api/v1/watch-items/<id> -H "Authorization: Bearer <A access_token>"   # 204
curl -s -o /dev/null -w '%{http_code}\n' localhost:8080/api/v1/watch-items/<id> -H "Authorization: Bearer <A access_token>"            # 404 NOT_FOUND
curl -s -o /dev/null -w '%{http_code}\n' localhost:8080/api/v1/watch-items                                                              # 401 UNAUTHORIZED
```

- 목록은 `updated_ms` 내림차순이고 `limit`은 기본 50·최대 100, `offset`은 기본 0이다. 범위를 벗어나면 400이다.
- 한 회원이 100개를 넘게 담으려 하면 409 `WATCH_LIMIT_EXCEEDED`다.
- 회원이 탈퇴하면 항목도 함께 지워진다.

```bash
mysql -u scope1090 -p -e "SELECT COUNT(*) FROM scope1090_auth.watch_items WHERE user_id=<A의 id>"   # 탈퇴 전 1 이상, 탈퇴 뒤 0
```

## 역할별 접근

ADMIN 계정은 가입 API로 만들 수 없다. 가입한 뒤 DB에서 역할을 직접 바꾼다.

```bash
mysql -u scope1090 -p -e "UPDATE scope1090_auth.users SET role='ADMIN' WHERE email='a@example.com'"
```

역할은 액세스 토큰에 들어 있어서 바꾼 뒤 다시 로그인하거나 토큰을 갱신해야 반영된다.

```bash
curl -s -o /dev/null -w '%{http_code}\n' localhost:8080/api/v1/status                                  # 401
curl -s -o /dev/null -w '%{http_code}\n' localhost:8080/api/v1/status -H "Authorization: Bearer <USER access_token>"   # 403 FORBIDDEN
curl -s localhost:8080/api/v1/status -H "Authorization: Bearer <ADMIN access_token>"                   # 200
curl -s -o /dev/null -w '%{http_code}\n' -X POST localhost:8080/api/v1/agent/query -H 'Content-Type: application/json' -d '{}'   # 401
curl -s -o /dev/null -w '%{http_code}\n' "localhost:8080/api/v1/aircraft/search?q=kal"                 # 공개(401/403이 아님)
```

- 지도 REST를 로그인 사용자에게만 열려면 `auth.map-public=false`로 실행한다(`--auth.map-public=false`). 이때 익명 요청은 401이다.
- WebSocket(`/ws/aircraft`)은 `auth.map-public`과 무관하게 항상 연결된다.
- 정의되지 않은 경로는 404 대신 익명이면 401, 로그인했으면 403이다.

## Agent 일일 한도 확인

`agent_usage`는 `scope1090_auth` 스키마에 있다. 한도를 낮춰 실행하면 빠르게 확인할 수 있다(`--agent.daily-limit-per-user=2`). 같은 질문은 60초 동안 캐시되고 일일 횟수를 쓰지 않으므로 질문을 바꿔 가며 호출한다.

```bash
for q in 하나 둘 셋; do
  curl -s -o /dev/null -w '%{http_code}\n' -X POST localhost:8080/api/v1/agent/query \
    -H "Authorization: Bearer <USER access_token>" -H 'Content-Type: application/json' \
    -d "{\"question\":\"$q\"}"
done   # 200, 200, 429 RATE_LIMITED
mysql -u scope1090 -p -e "SELECT * FROM scope1090_auth.agent_usage"   # call_count = 2
```

- 이 확인은 모델을 실제로 호출하므로 크레딧이 든다.
- 다른 계정의 토큰으로 같은 호출을 하면 계정별로 따로 센다.

## 이상 조사 종단 확인

Kafka·MySQL·Redis, `application-local.yml`(api, sink의 `*.mysql.*`), `infra/data/airports.csv`(`bash tools/fetch-static.sh`)가 필요하다. 호스트 3306을 이미 쓰는 로컬 MySQL 서비스가 있으면 Docker의 MySQL이 시작되지 않으니 먼저 중지한다.

1. `docker compose --env-file ../.env up -d kafka redis mysql`과 `bash scripts/create-topics.sh`를 실행한다.
2. processor, sink, collector를 순서대로 띄워 수 분 이상 항적을 쌓는다. `SIGNAL_LOST`는 마지막 수신 후 5분이 지나야 생긴다.
3. api는 모델 호출이 드는 설정(`AGENT_ENABLED=true`, 모델 키, 필요하면 `AGENT_BASE_URL`, `AGENT_MODEL`)과 `JWT_SECRET`을 환경변수로 주고 띄운다.
4. `event_analyses`의 `status`와 `claims`, 지표 `agent_investigations_total`로 결과를 확인한다.

주의: collector와 processor를 켜 둔 채 api를 켜면 새 `SIGNAL_LOST`가 계속 호출을 일으킨다. 호출 수는 `AGENT_INVESTIGATOR_MAX_PER_HOUR`(기본 30)로 제한되고, 상한을 넘은 이벤트는 `agent_investigations_skipped_total{reason="capped"}`로 센다. 더 적은 호출로 확인하려면 이 값을 낮추거나(예: 5) 이벤트 발행을 멈추고 `AGENT_INVESTIGATOR_MAX_AGE_MS`를 줄여서(예: 1000) api를 띄운다. 처리 속도는 건당 6~10초다. 상한과 쿨다운은 메모리 기준이라 재기동하면 초기화되고, 이미 소비한 이벤트는 다시 읽지 않는다.

Agent 질의는 `curl`로 한글 본문을 보내면 Windows Git Bash에서 400이 날 수 있다. 영어 질문으로 같은 요청이 200이 되는 것을 확인했다.
