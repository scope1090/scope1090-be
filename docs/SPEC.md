# scope1090 구현 명세서 (Spec v2.0, 2026-12-13)

실시간 항공기 항적을 수집·처리·조회하는 스트리밍 백엔드 시스템이다. Kafka 기반 대용량 파이프라인과 AI Agent로 구성되며, 프론트는 정적 HTML 1장이다.

---

## 0. 이 문서를 읽는 구현자(사람/AI)에게

1. 이 문서는 **계약**이다. 필드명, 토픽명, 엔드포인트, 임계값은 여기 적힌 그대로 구현한다. 바꿔야 하면 코드를 먼저 바꾸지 말고 이 문서를 수정(변경 이력 기록)한 뒤 구현한다.
2. 모호하면 **가장 단순한 쪽**을 고르고 `docs/decisions.md`에 한 줄(날짜, 결정, 이유)로 남긴다. 이 문서와 충돌하면 `decisions.md`의 최신 번호가 우선한다. 추측으로 기능을
   추가하지 않는다.
3. 단계(P0~P6) 순서를 지킨다. **인증(P6)은 AI Agent(P5)까지 끝난 뒤에만** 만든다. 그 전에는 인증 관련 코드, 의존성, 테이블을 만들지 않는다.
4. 각 모듈은 단위 테스트를 함께 제출한다. 완료 기준(DoD)은 각 단계 끝에 적혀 있다.
5. `System.currentTimeMillis()`를 직접 호출하지 않는다. 시간은 주입된 `java.time.Clock`을 쓴다(단, processor는 8장의 시간 모델을 따른다).
6. 개발 규칙(구조, 의존 방향, Git, CI)은 `docs/CONVENTIONS.md`를 따른다. DB 스키마의 실행 원본은 `infra/mysql/init/01_schema.sql`
   이며 `docs/schema/`에 같은 내용과 설명이 있다.
7. 외부 서비스의 URL, 응답 필드, 요금/한도는 바뀔 수 있다. 문서에서 "(검증 필요)"로 표시한 항목은 구현 전에 공식 문서로 확인한다.

### 0.1 변경 이력

| 버전  | 날짜         | 내용                                                                                      |
|-----|------------|-----------------------------------------------------------------------------------------|
| 1.0 | 2026-12-13 | 최초 작성 (SkyTrack)                                                                        |
| 2.0 | 2026-12-13 | scope1090 명세: 이력 저장 MySQL(D5, D6), 앱 내부 구조(D9), 수집 범위 한국(D13), 항적 조회 24시간·이벤트 enum(D14) |
| 2.1 | 2026-12-13 | 데이터 소스 확정: 실시간 adsb.fi(예비 adsb.lol), 리플레이 adsb.lol 과거 기록, OpenSky 예약(D17), 수집·충돌 규칙(D18). 9.2, 6.1, 10, 12, 13, 17장 반영 |
| 2.2 | 2026-12-14 | 편명·등록번호 유지와 sink-redis 교체 방식(D19). 6.2, 9.3, 9.4.1, 12장 반영 |
| 2.3 | 2026-12-14 | 리플레이를 collector 밖의 가짜 소스 서버로 변경(D20). 3, 6.1, 8, 9.2, 10, 12, 13장 반영 |
| 2.4 | 2026-12-14 | tombstone 주기 작업을 P1로 이동, tombstone 1회 발행과 헤더 규칙(D21). 8, 9.3, 11, 13장 반영 |
| 2.5 | 2026-12-14 | `on_ground` 추정은 조건을 만족할 때만 true로 하고 그 외에는 비워 둠, phase에서 값이 없을 때의 처리(D22). 9.3.3, 9.3.5 반영 |
| 2.6 | 2026-12-14 | sink-redis의 처리 불가 메시지의 DLQ 발행·재시도 규칙과 GEO 생략 조건(D23). 6.4, 7.1, 9.4.1, 9.4.4 반영 |
| 2.7 | 2026-12-15 | MySQL 접근을 MyBatis로 하고 DB 접속 정보를 `application-local.yml`에 둠(D24). 2, 9.4.2, 10장 반영 |
| 2.8 | 2026-12-15 | api가 반영할 수 없는 상태 메시지는 로그만 남김(D25), /status 응답 필드(D26). 9.5.1, 9.5.2 반영 |
| 2.9 | 2026-12-16 | 항공기 조회 REST 1·2의 조회 방식, 응답, 오류 규칙(D27). 9.5.2 반영 |
| 2.10 | 2026-12-16 | WebSocket 구독의 상한 처리와 오류 규칙(D28). 9.5.3 반영 |
| 2.11 | 2026-12-19 | 복원할 수 없는 Redis 상태의 처리(D29), WebSocket 허용 출처와 느린 클라이언트 판정(D30), 프론트를 `scope1090-fe`로 변경(D31). 2, 3, 9.5.1, 9.5.2, 9.5.3, 9.5.4, 10, 13장 반영 |
| 2.12 | 2026-12-19 | 항적 조회의 기본 시각·빈 결과·구간 분리(D32), 검색(D33), 이벤트 조회(D34), 공항 교통 현황(D35), PartitionManager 규칙과 메트릭(D36), api 지표 이름과 종단 지연 기록 범위(D37). 9.4.3, 9.4.4, 9.5.2, 11장 반영 |
| 2.13 | 2026-12-20 | 오염 주입 판정 기준(중복 기대값 보정, 허용 오차, 기준 실행 2회 이상)과 주입 점의 집계 규칙(D38). 8.2, 9.2.3, 12장, 13장 P3 반영 |
| 2.14 | 2026-12-21 | P6 인증 첫 구현: 저장소는 MyBatis와 스키마 접두사 사용, 오류 코드 `INVALID_CREDENTIALS`·`UNAUTHORIZED`·`EMAIL_ALREADY_EXISTS`, 비밀번호 72바이트 상한. 9.5.2, 15장 반영 |
| 2.15 | 2026-12-21 | P6 리프레시 토큰: 불투명 난수 토큰, 로그인마다 가족(family) 생성, 재사용·동시 갱신 경쟁 시 가족 전체 폐기, 오류 코드 `INVALID_REFRESH_TOKEN`. 9.5.2, 15장 반영 |
| 2.16 | 2026-12-21 | P6 역할별 접근 정책: 지도 REST는 기본 공개(`auth.map-public`으로 USER 이상 전환), Agent는 USER 이상, `/status`는 ADMIN, 정의되지 않은 경로는 기본 거부. 오류 코드 `FORBIDDEN`(403). `JWT_SECRET`이 없거나 32바이트 미만이면 기동 실패. 9.5.2, 15장 반영 |
| 2.17 | 2026-12-21 | 이상 조사 Agent의 시간당 전체 호출 상한(`agent.investigator.max-per-hour`, 기본 30)과 `capped` 건너뜀 지표. 14.3, 14.5 반영 |
| 2.18 | 2026-12-21 | 사용자별 Agent 일일 호출 한도(`agent.daily-limit-per-user`, 기본 50)와 `daily_limited` 지표. 14.1, 14.5, 15 반영 |
| 2.19 | 2026-12-21 | 로그인 시도 횟수 제한: 접속 IP와 정규화한 이메일 조합마다 분당 5회(`auth.login-limit-per-minute`), 초과 시 429 `RATE_LIMITED`. 9.5.2, 15장 반영 |
| 2.20 | 2026-12-22 | 회원 정보 수정(`PATCH /api/v1/me`)과 회원 탈퇴(`DELETE /api/v1/me`): 탈퇴는 `users` 행 삭제, 비밀번호 재입력, 로그인과 같은 시도 제한 적용(D39). 9.5.2, 15장 반영 |
| 2.21 | 2026-12-22 | 도메인 데이터를 관심 항공기와 메모로 정하고 CRUD API 5개와 오류 코드 `ALREADY_WATCHED`·`WATCH_LIMIT_EXCEEDED` 추가, 전체 조회에서 메모는 작성자만 보임(D40). 9.5.2, 15장 반영 |

---

## 1. 목표와 범위

### 1.1 목표

- 항공기 위치 데이터를 실시간으로 수집, 정제, 저장, 조회, 푸시하는 파이프라인을 Kafka 기반으로 구현한다.
- 과거 데이터를 **배속 리플레이**해 초당 수만 건 수준의 부하를 재현하고, 처리량/지연/장애 복구를 **수치로 측정**한다.
- 파이프라인 위에 AI Agent(질의, 이상 조사)를 안전하게 붙인다. 정확성이 최우선이다.

### 1.2 비목표

- 상업 서비스, 다중 사용자 운영, 모바일 앱, 프론트엔드 품질 최적화
- 출발지/목적지/ETA 제공(ADS-B에 없는 정보). 이륙/착륙은 이벤트로만 기록한다.
- 한국 항공영역 밖의 실시간 수집(D13)
- 군용/기밀 항적, 위성 ADS-B

### 1.3 계약의 단일 출처

- 계약(스키마, 토픽, REST/WS)은 이 문서가 단일 출처다.

### 1.4 저작권/약관

- 데이터 출처 표기를 화면 하단에 넣는다(adsb.fi, adsb.lol 등 사용한 소스). adsb.fi는 출처 표기와 홈페이지 링크가 필수이고, adsb.lol 과거 기록은 ODbL 1.0이다(출처 표기, 가공한 데이터베이스를 공개할 때 같은 조건).
- adsb.fi는 개인·비상업 사용만 허용한다. OpenSky(예약 소스)는 비상업(연구/교육) 이용 전제이고 클라우드 IP가 차단될 수 있으니 **로컬 PC에서 실행**한다.
- 타 서비스(FlightAware 등)의 로고, 아이콘, 코드, 디자인 자산을 복사하지 않는다.
- 지도 타일은 OSM 공개 타일 서버의 대량 사용이 금지되어 있으므로 사용하지 않는다. 개발 중에는 MapLibre 데모 스타일을 쓰고, 이후 무료 티어 제공처나 자체 호스팅(PMTiles)으로 교체한다.

---

## 2. 기술 스택

버전은 **권장**이며, 최초 구축 시 호환성을 확인해 `gradle/libs.versions.toml`에 고정한다.

| 영역        | 선택                                                                                                                                                     |
|-----------|--------------------------------------------------------------------------------------------------------------------------------------------------------|
| 언어/빌드     | Java 21, Gradle 멀티모듈                                                                                                                                   |
| 프레임워크     | Spring Boot 4.x (Web, Actuator, WebSocket, Spring for Apache Kafka). collector/sink/api는 Spring Kafka, processor는 Kafka Streams(Spring은 설정/수명주기만) — D4 |
| 스트림 처리    | Kafka Streams (**Processor API** 사용), 클라이언트 3.7 이상 권장                                                                                                  |
| 브로커       | Apache Kafka (KRaft, 단일 브로커), Kafka UI                                                                                                                 |
| 최신 상태 저장  | Redis 7 (Lettuce)                                                                                                                                      |
| 이력·이벤트 저장 | MySQL 8.0 (InnoDB, 일 단위 RANGE 파티션, MyBatis, JDBC `rewriteBatchedStatements=true`) — D6, D24                                                            |
| 직렬화       | JSON (Jackson). Schema Registry는 사용하지 않음                                                                                                               |
| 관측        | Micrometer + Prometheus + Grafana, kafka-exporter                                                                                                      |
| 테스트       | JUnit 5, AssertJ, Testcontainers(Kafka, Redis, MySQL), ArchUnit, `TopologyTestDriver`                                                                  |
| 포맷/품질     | Spotless(google-java-format), Lombok 미사용(record 사용)                                                                                                    |
| 프론트       | `scope1090-fe` 저장소 (Vue 3, Vite, MapLibre GL JS + deck.gl, D31)                                                                                         |
| (P5) LLM  | Anthropic Messages API (도구 호출)                                                                                                                         |
| (P6) 인증   | Spring Security 7, MySQL (D5)                                                                                                                          |

---

## 3. 저장소 구조

```
scope1090/
├─ build.gradle / settings.gradle / gradle/libs.versions.toml
├─ common/        # org.teamerum.common: model/(AircraftReport, AircraftState, AircraftEvent, EventType, DlqEnvelope, Bbox), geo/(GeoUtil, AirportIndex), Units, Json  (Spring 빈 없음)
├─ collector/     # org.teamerum.collector: source/(SourceAdapter, AdsbAdapter), kafka/ReportPublisher, config/   (port 8081)
├─ processor/     # org.teamerum.processor: domain/(Validator, PhaseClassifier, GeofenceRule, EventRule, TrackContext — 순수 Java), topology/(TopologyConfig, TrackProcessor), config/   (port 8082)
├─ sink/          # org.teamerum.sink: port/(TrackPointWriter, EventWriter, StateWriter), adapter/in/kafka/*Listener, adapter/out/mysql/(Mysql*Writer, PartitionManager), adapter/out/redis/RedisStateWriter   (port 8083)
├─ api/           # org.teamerum.api: port/(TrackPointReader, EventReader, AircraftReader), adapter/in/(rest, ws, kafka), adapter/out/(mysql, redis), live/(LiveIndex, CellIndex), auth/(P6, 레이어드), (P5) agent   (port 8080)
├─ infra/
│  ├─ docker-compose.yml           # Kafka(KRaft), Kafka UI, Redis, MySQL, (Prometheus, Grafana)
│  ├─ mysql/init/*.sql             # infra/mysql/init/01_schema.sql 에서 복사/연결
│  ├─ prometheus/prometheus.yml
│  ├─ grafana/dashboards/*.json
│  ├─ scripts/create-topics.sh
│  └─ data/ (airports.csv 등, git 제외)
├─ tools/         # 정적 데이터 내려받기
├─ docs/          # SPEC.md(이 문서), decisions.md, CONVENTIONS.md, schema/(DDL, ERD, DB-GUIDE)
└─ testdata/      # 골든 데이터셋(jsonl)
```

리플레이용 가짜 소스 서버와 데이터 준비 스크립트는 별도 저장소(이름 미정)에 둔다(D20, 9.2.3).

- 프로젝트명 **scope1090**, 기본 패키지 `org.teamerum.<module>` (D8). 앱 내부 구조는 포트-어댑터 라이트(D9): `domain`은 Spring/Kafka/JDBC를
  import하지 않고, 어댑터가 도메인/포트를 호출한다. 로그인(P6)만 레이어드, DDD는 쓰지 않는다. 상세 규칙은 CONVENTIONS.md.
- 모듈 의존: `collector`, `processor`, `sink`, `api` → `common`. 앱 모듈끼리는 서로 의존하지 않는다(ArchUnit으로 검사).

---

## 4. 인프라 (Docker Compose)

앱(collector, processor, sink, api)은 개발 중 **호스트에서 `gradle bootRun`** 으로 실행하고, compose는 인프라만 올린다.

| 서비스            | 이미지(예)                     | 호스트 포트                      | 비고                                      |
|----------------|----------------------------|-----------------------------|-----------------------------------------|
| kafka          | `apache/kafka`             | 29092(호스트용), 9092(컨테이너 내부용) | KRaft 단일 노드                             |
| kafka-ui       | `provectuslabs/kafka-ui`   | 8090                        | 토픽/lag 확인                               |
| redis          | `redis:7`                  | 6379                        |                                         |
| mysql          | `mysql:8.0`                | 3306                        | `infra/mysql/init` 실행(DDL), 문자셋 utf8mb4 |
| prometheus     | `prom/prometheus`          | 9090                        | 앱 actuator 스크레이프                        |
| grafana        | `grafana/grafana`          | 3000                        |                                         |
| kafka-exporter | `danielqsj/kafka-exporter` | 9308                        | 컨슈머 lag 지표                              |

Kafka 필수 환경변수(단일 노드 KRaft):

```yaml
KAFKA_NODE_ID: 1
KAFKA_PROCESS_ROLES: broker,controller
KAFKA_LISTENERS: PLAINTEXT://:9092,CONTROLLER://:9093,EXTERNAL://:29092
KAFKA_ADVERTISED_LISTENERS: PLAINTEXT://kafka:9092,EXTERNAL://localhost:29092
KAFKA_LISTENER_SECURITY_PROTOCOL_MAP: CONTROLLER:PLAINTEXT,PLAINTEXT:PLAINTEXT,EXTERNAL:PLAINTEXT
KAFKA_CONTROLLER_QUORUM_VOTERS: 1@kafka:9093
KAFKA_CONTROLLER_LISTENER_NAMES: CONTROLLER
KAFKA_INTER_BROKER_LISTENER_NAME: PLAINTEXT
KAFKA_OFFSETS_TOPIC_REPLICATION_FACTOR: 1
KAFKA_TRANSACTION_STATE_LOG_REPLICATION_FACTOR: 1
KAFKA_TRANSACTION_STATE_LOG_MIN_ISR: 1
KAFKA_GROUP_INITIAL_REBALANCE_DELAY_MS: 0
```

호스트 앱의 `bootstrap.servers`는 `localhost:29092`이다.

환경변수/비밀값은 `.env`(git 제외)로
관리한다: `OPENSKY_CLIENT_ID`, `OPENSKY_CLIENT_SECRET`, `MYSQL_ROOT_PASSWORD`, `MYSQL_APP_PASSWORD`, `ANTHROPIC_API_KEY`(
P5), `JWT_SECRET`(P6). `.env.example`에는 키 이름만 둔다..

---

## 5. 공통 규약

### 5.1 단위와 형식 (전 모듈 공통, 위반 금지)

| 항목       | 규약                                                                                                   |
|----------|------------------------------------------------------------------------------------------------------|
| 위경도      | WGS84 십진수 도(deg), 위도 -90~90, 경도 -180~180                                                             |
| 고도       | 피트(ft), 필드명 접미사 `_ft`                                                                                |
| 속도       | 노트(kt), `_kt`                                                                                        |
| 수직속도     | 분당 피트(fpm), `_fpm`                                                                                   |
| 침로       | 진방위 0~360도, `_deg`                                                                                   |
| 시각       | epoch **밀리초 UTC**(long), 접미사 `_ms`                                                                   |
| 거리       | 코드 내부 계산은 km 또는 nm이며 변수명에 단위를 쓴다(`distanceKm`)                                                       |
| icao24   | 소문자 16진수 6자리, 정규식 `^[0-9a-f]{6}$`                                                                    |
| callsign | 앞뒤 공백 제거, 대문자, 최대 8자, 없으면 null                                                                       |
| JSON     | 필드명 snake_case, null 필드는 직렬화 생략(`NON_NULL`), 역직렬화 시 알 수 없는 필드 무시, 모든 메시지에 `schema_version`(정수, 현재 1) |

### 5.2 단위 변환 상수

`m→ft: ×3.28084`, `m/s→kt: ×1.943844`, `m/s→fpm: ×196.850394`, `1nm = 1.852km`.

### 5.3 지리 유틸 (`common`의 `GeoUtil`)

- `haversineKm(lat1, lon1, lat2, lon2)`
- `bboxContains(bbox, lat, lon)` : `min_lon > max_lon` 이면 날짜변경선을 넘는 bbox로 해석(경도 `>= min_lon` 또는 `<= max_lon`)
- 날짜변경선 근처 선분/거리 계산은 경도 차이를 `((Δ+540)%360)-180` 으로 정규화한다.

---

## 6. 도메인 모델 (JSON 계약)

### 6.1 AircraftReport — `aircraft.raw` 값

collector가 정규화해 발행하는 원본 위치 보고.

| 필드             | 타입      | 필수 | 설명                                        |
|----------------|---------|----|-------------------------------------------|
| schema_version | int     | O  | 1                                         |
| icao24         | string  | O  | 5.1 규약                                    |
| callsign       | string  |    |                                           |
| registration   | string  |    | 소스가 주면                                    |
| lat, lon       | double  | O  | 위치 없는 레코드는 collector가 발행하지 않음             |
| alt_baro_ft    | int     |    | 기압고도                                      |
| alt_geom_ft    | int     |    | GNSS 고도                                   |
| gs_kt          | double  |    | 대지속도                                      |
| track_deg      | double  |    |                                           |
| vrate_fpm      | int     |    |                                           |
| on_ground      | boolean |    | 모르면 생략                                    |
| squawk         | string  |    | 4자리                                       |
| ts_event_ms    | long    | O  | 위치가 **측정된** 시각(소스 시각)                     |
| ts_ingest_ms   | long    | O  | collector가 정한 수집 시각. 라이브=응답 수신 시점 벽시계, 리플레이(`source=replay`)=응답의 `now`(시뮬레이션 시계, 8.1, 9.2.3) |
| source | string | O | `adsb_fi` / `adsb_lol` / `replay` (`opensky`는 예약) |
| sig_type | string | | 신호 종류(`adsb_icao`, `adsb_icao_nt`, `mlat` 등). 소스가 주면. `track_points.sig_type`에 저장(D18, #20) |

Kafka 헤더: `emit_wall_ms`(collector가 발행 시점 벽시계 epoch ms를 UTF-8 문자열로), `schema_version`.

```json
{
  "schema_version": 1,
  "icao24": "71be12",
  "callsign": "KAL123",
  "lat": 37.4602,
  "lon": 126.4407,
  "alt_baro_ft": 12000,
  "gs_kt": 280.5,
  "track_deg": 91.2,
  "vrate_fpm": -800,
  "on_ground": false,
  "squawk": "1200",
  "ts_event_ms": 1765595000000,
  "ts_ingest_ms": 1765595003000,
  "source": "adsb_fi"
}
```

### 6.2 AircraftState — `aircraft.state` 값 (항공기별 최신)

AircraftReport의 모든 필드(위치/운동 정보) + 아래 파생 필드.

| 필드            | 타입       | 설명                                                                |
|---------------|----------|-------------------------------------------------------------------|
| first_seen_ms | long     | 처음 관측된 `ts_event_ms`                                              |
| phase         | string   | `GROUND` / `CLIMB` / `LEVEL` / `CRUISE` / `DESCENT` / `UNKNOWN`   |
| flags         | string[] | `ALT_SUSPECT`, `SPEED_SUSPECT`, `POS_RESET`, `ON_GROUND_INFERRED` |

- `callsign`, `registration`은 입력에 없으면 직전 값이 들어갈 수 있다(D19). `late=true`인 `clean`은 채우지 않는다.
- 값이 `null`인 레코드(**tombstone**)는 "추적 종료(제거)"를 뜻한다(9.3.8).

### 6.3 AircraftEvent — `aircraft.events` 값

| 필드               | 타입     | 설명                                                            |
|------------------|--------|---------------------------------------------------------------|
| schema_version   | int    | 1                                                             |
| event_id         | string | **결정적 ID**: `{type}:{icao24}:{ts_event_ms}` (재처리 시 같은 ID, 멱등) |
| type             | string | 아래 표                                                          |
| icao24, callsign | string |                                                               |
| ts_event_ms      | long   | 이벤트 발생(관측) 시각                                                 |
| lat, lon         | double |                                                               |
| airport_icao     | string | 관련 공항(있으면)                                                    |
| details          | object | 유형별 부가정보                                                      |

| type                         | 발생 조건                                                    | details 예                                                     |
|------------------------------|----------------------------------------------------------|---------------------------------------------------------------|
| TAKEOFF                      | `on_ground` true→false                                   | `{"airport_match_km":3.2}` (근처 공항이 있을 때만, `airport_icao`에 기록) |
| LANDING                      | false→true                                               | `{"airport_match_km":1.1}` (동일)                               |
| AIRPORT_ENTER / AIRPORT_EXIT | 공항 구역 진입/이탈(히스테리시스)                                      | `{"distance_km":12.4}`                                        |
| EMERGENCY_SQUAWK             | squawk가 7500/7600/7700으로 **전환될 때**                       | `{"squawk":"7700"}`                                           |
| RAPID_DESCENT                | `vrate_fpm <= -6000` 이고 고도 > 2000ft, 회복(> -3000)될 때까지 1회 | `{"vrate_fpm":-6400}`                                         |
| SIGNAL_LOST                  | 비행 중 마지막 수신 후 5분 경과(1회)                                  | `{"last_seen_ms":...}`                                        |

- `type`은 `common`의 **`EventType` enum**이다(D14).
  값: `TAKEOFF, LANDING, AIRPORT_ENTER, AIRPORT_EXIT, EMERGENCY_SQUAWK, RAPID_DESCENT, SIGNAL_LOST`. 추가는 가능하지만 이름 변경/삭제는
  계약 변경(`contract`)이며 DB의 기존 문자열과 어긋난다.

### 6.4 DLQ 봉투 — `aircraft.dlq` 값

```json
{
  "schema_version": 1,
  "reason": "LAT_LON_RANGE",
  "detail": "lat=123.4",
  "source_topic": "aircraft.raw",
  "source_partition": 3,
  "source_offset": 1048,
  "original_value": "<원본 문자열, 최대 4096자>",
  "failed_at_stream_ms": 1765595000000
}
```

`reason`
값: `PARSE_ERROR`, `INVALID_ICAO24`, `LAT_LON_RANGE`, `NULL_ISLAND`, `FUTURE_TIMESTAMP`, `IMPLIED_SPEED_TOO_HIGH`, `TOO_LATE`, `INTERNAL_ERROR`.

sink(redis, mysql)는 stream time이 없으므로 `failed_at_stream_ms`에 Kafka 레코드 timestamp를 넣는다(D23).

### 6.5 API 뷰 — AircraftView

AircraftState 필드 + 서버 계산 필드: `age_sec`(= `stream_now_ms - ts_event_ms` 초), `stale`(age_sec > 60), `quality`(`flags`가
비면 `OK`, 아니면 `SUSPECT`).

---

## 7. Kafka 명세

### 7.1 토픽

| 토픽              | 키      | 파티션 | 정책                    | 값                                       | 생성/소비                                          |
|-----------------|--------|-----|-----------------------|-----------------------------------------|------------------------------------------------|
| aircraft.raw    | icao24 | 12  | delete, retention 3일  | AircraftReport                          | collector → processor                          |
| aircraft.clean  | icao24 | 12  | delete, retention 3일  | AircraftState형(검증·중복제거 통과 + `late` 플래그) | processor → sink-mysql-clean                   |
| aircraft.state  | icao24 | 12  | **compact**           | AircraftState 또는 tombstone              | processor → sink-redis, api                    |
| aircraft.events | icao24 | 6   | delete, retention 7일  | AircraftEvent                           | processor → sink-mysql-events, api, (P5) agent |
| aircraft.dlq    | (없음)   | 3   | delete, retention 14일 | DLQ 봉투                                  | processor, sink-redis, sink-mysql-clean, sink-mysql-events → (수동 확인) |

- `aircraft.clean`의 값은 AircraftState와 동일 스키마에 `late`(boolean) 필드를 추가한 형태이다. `late=true`는 순서가 뒤바뀌어 늦게 도착한 점이며 **state
  토픽에는 반영하지 않는다**.
- 생성 스크립트: `infra/scripts/create-topics.sh` (replication-factor 1, min.insync.replicas 1).
- 키는 항상 `icao24` 문자열(UTF-8).
- 파티션 수는 이후 늘리면 키→파티션 매핑이 바뀌므로 **처음 값을 유지**한다.

### 7.2 프로듀서 설정 (collector)

```
acks=all
enable.idempotence=true
compression.type=lz4
linger.ms=20
batch.size=65536
request.timeout.ms=10000
delivery.timeout.ms=30000
```

`delivery.timeout.ms`는 `linger.ms + request.timeout.ms` 이상이어야 한다. `request.timeout.ms`의 기본값(30000)을 쓰면 위 값에서 프로듀서 생성이 실패하므로 10000으로 낮춘다.

직렬화 실패(영구 오류)는 재시도하지 않고 로그와 메트릭만 남긴다.

### 7.3 컨슈머 그룹

| 그룹 ID                     | 구독              | 앱         | 비고                                           |
|---------------------------|-----------------|-----------|----------------------------------------------|
| `track-processor`         | aircraft.raw    | processor | Kafka Streams `application.id`               |
| `sink-redis`              | aircraft.state  | sink      |                                              |
| `sink-mysql-clean`        | aircraft.clean  | sink      |                                              |
| `sink-mysql-events`       | aircraft.events | sink      |                                              |
| `api-state-{instanceId}`  | aircraft.state  | api       | 인스턴스마다 **서로 다른** 그룹(브로드캐스트 소비), `earliest`부터 |
| `agent-investigator` (P5) | aircraft.events | api       |                                              |

싱크/일반 컨슈머 공통 설정: `enable.auto.commit=false`, 배치 리스너 + 수동 커밋(처리 성공 후
ack), `max.poll.records=500`, `auto.offset.reset=earliest`.

### 7.4 전달 보장

- 기본은 **at-least-once + 멱등 싱크**. 중복 처리 시 결과가 같아야 한다.
- Kafka Streams는 `processing.guarantee=at_least_once`가 기본이고, P4에서 `exactly_once_v2`로 바꿔 처리량 변화를 측정한다(단일 브로커는 트랜잭션 로그 복제
  설정 1 필요).

### 7.5 Kafka Streams 설정 (processor)

```
application.id=track-processor
num.stream.threads=2
commit.interval.ms=1000
replication.factor=1            # 내부 토픽(changelog 등)
state.dir=./build/streams-state
default.timestamp.extractor=org.teamerum.processor.topology.IngestTimestampExtractor
```

`IngestTimestampExtractor`는 값의 `ts_ingest_ms`를 레코드 타임스탬프로 반환한다(파싱 실패 시 Kafka 레코드 타임스탬프). 이 값이 곧 **stream time**이 된다. 단, 값이 직전 파티션 시각보다 `validation.max-ingest-jump-ms`(기본 24시간)를 넘게 앞서면 파티션 시각을 대신 반환해 stream time이 한 번에 밀리지 않게 한다(경고 로그와 `processor_ingest_clamped_total`). 정상적인 긴 중단 뒤에도 이 값을 넘으면 stream time이 멈출 수 있으며, 이때는 processor를 재기동해 상태를 초기화한다.

---

## 8. 시간 모델 (가장 중요한 설계 규칙)

라이브와 리플레이에서 **같은 코드**가 동작해야 하므로, processor의 모든 시간 비교는 **stream time(= ts_ingest_ms 기반)과 `ts_event_ms`** 로만 한다.

### 8.1 시각 정의

| 이름                 | 의미            | 라이브  | 리플레이                     |
|--------------------|---------------|------|--------------------------|
| `ts_event_ms`      | 위치 측정 시각(소스)  | 소스 값 | 원본 파일 값(보정 없음)           |
| `ts_ingest_ms`     | collector의 시계 | 벽시계  | **시뮬레이션 시계** = 스냅샷 `now` |
| `emit_wall_ms`(헤더) | 실제 발행 시 벽시계   | 벽시계  | 벽시계                      |

리플레이의 `now`는 collector 밖의 가짜 소스 서버가 응답에 담아 내려 준다(9.2.3).

### 8.2 규칙

- 리플레이는 `ts_event_ms`를 **스케일링/보정하지 않는다**. 배속은 가짜 소스 서버가 실제 경과 시간에 곱해 시뮬레이션 시각 `T`를 진행시키는 비율이고(9.2.3), 폴링 사이의 시뮬레이션 간격은 `주기 × 배속`이 된다. 각 점의 `ts_event_ms`는 원본 그대로다. (시각을 압축하면 겉보기 속도가 배속만큼 커져 "순간이동" 검증이 오작동한다.)
- processor는 벽시계를 쓰지 않는다. 오래된 항공기 정리 등은 **STREAM_TIME 펑추에이터**로 한다.
- API의 `stream_now_ms` = 상태 토픽에서 본 **최대 `ts_ingest_ms`**. 신선도(`age_sec`, `stale`)는 이 값 기준으로 계산한다(라이브/리플레이 공통).
- **종단 지연** = 클라이언트(또는 api 송신) 시점 벽시계 − `emit_wall_ms`. 헤더는 processor가 출력 레코드에 그대로 **전파**한다(상태 레코드는 입력 레코드의 헤더 값을 복사). 단, tombstone(9.3.8)은 입력 레코드가 없으므로 `schema_version` 헤더만 붙인다.

---

## 9. 모듈 명세

### 9.1 common

- record: `AircraftReport`, `AircraftState`, `AircraftEvent`, `DlqEnvelope`, `Bbox`
- `Json`(공용 ObjectMapper 설정: snake_case, NON_NULL, 알 수 없는 필드 무시), `Units`(5.2), `GeoUtil`(5.3)
- `AirportIndex`: `infra/data/airports.csv`(OurAirports 형식)를 읽어 메모리 인덱스를 만든다.
    - 사용
      컬럼: `ident`, `type`, `name`, `latitude_deg`, `longitude_deg`, `elevation_ft`, `iso_country`, `iata_code`, `scheduled_service`
    - 필터: `type`이 `large_airport` 또는 `medium_airport` 이고 `scheduled_service=yes`
    - `nearest(lat, lon, maxKm)`: 1도 격자 인덱스로 후보를 추린 뒤 haversine으로 확정. 없으면 empty
    - `byIcao(ident)`
- 정적 데이터 내려받기: `tools/fetch-static.sh` (OurAirports `airports.csv`). URL은 구현 시 공식 페이지에서 확인(검증 필요).

### 9.2 collector

**책임**: 외부 소스에서 위치를 읽어 AircraftReport로 정규화하고 `aircraft.raw`에 발행한다.

```
interface SourceAdapter { List<AircraftReport> poll() ; }   // 소스 어댑터
```

현재 코드에는 이 인터페이스가 없고 `AdsbAdapter` 클래스 하나가 adsb.fi와 adsb.lol, replay 서버를 호출한다(소스 차이는 `collector.adsb.base-url`과 `collector.source`로만 나뉜다). 다른 형식의 소스를 추가할 때 인터페이스를 도입한다.

설정 `collector.source = adsb_fi | adsb_lol | replay`(발행하는 `source` 값. 하나만 활성. `opensky`는 예약이며 어댑터를 아직 만들지 않는다, D17). `replay`이면 어댑터는 그대로 두고 `collector.adsb.base-url`을 가짜 소스 서버로 바꾼다(9.2.3, D20).

#### 9.2.1 adsb.fi 어댑터 (기본 라이브 소스)
- 호출: `GET https://opendata.adsb.fi/api/v3/lat/{lat}/lon/{lon}/dist/{nm}` (`dist` 최대 250). 인증 없음, 요청 본문 없음. 공개 API는 **초당 1회** 제한이고 개인·비상업 사용만 허용하며 출처 표기와 링크가 필수다. 폐기 예정인 v2는 응답 키가 달라 쓰지 않는다.
- **수집 범위**: 반경 250nm 원 하나로는 bbox(33,124,39,132)의 모서리가 덮이지 않는다(대전 중심 기준 모서리까지 226~304nm). 원 두 개를 쓴다: 중심 (36.0, 125.0)과 (36.0, 130.0), 반경 250nm(`collector.adsb.circles`). 두 응답을 `hex` 기준으로 합치되 **같은 `hex`가 양쪽에 있으면 `ts_event_ms`가 큰(최신) 점 하나만 남긴다**(두 원에 모두 잡힌 항공기는 점이 서로 다르고 호출 순서와 결과가 무관해야 한다). **bbox 밖 레코드는 폐기**한다(`collector_dropped_total{reason="out_of_bbox"}`).
- 응답: `{"ac":[...], "now": <ms 13자리>, "total": N}`. **값이 없는 키는 null이 아니라 키 자체가 빠진다**(파서가 "없음"을 처리해야 한다).
- 필드 매핑:

| 원본 | → AircraftReport |
|---|---|
| `hex` | icao24 (소문자 6자리 hex가 아니면 DLQ `INVALID_ICAO24`. `~`로 시작하는 비ICAO 주소는 폐기) |
| `lat`, `lon` | lat, lon (없으면 **레코드 폐기**, `collector_dropped_total{reason="no_position"}`) |
| `now`, `seen_pos` | ts_event_ms = `now - round(seen_pos*1000)` (`seen_pos` 없으면 `now`) |
| `alt_baro` | alt_baro_ft (숫자면 그대로. **`"ground"`면 생략하고 `on_ground=true`**, 숫자면 `on_ground=false`, 키가 없으면 `on_ground` 생략) |
| `alt_geom` | alt_geom_ft |
| `gs` | gs_kt |
| `track` | track_deg |
| `baro_rate` | vrate_fpm |
| `squawk` | squawk |
| `flight` | callsign (trim, 대문자, 빈 문자열이면 생략) |
| `r` | registration |
| `type` | sig_type |

- `ts_ingest_ms` = 응답 수신 시점 벽시계(`source=replay`이면 응답의 `now`, 9.2.3), `source` = `collector.source` 값(기본 `adsb_fi`).
- 호출 주기: `collector.adsb.poll-interval-ms=5000`. 원 0 → 원 1 순서로 호출하고 두 호출 사이에 `call-gap-ms`(1200)만큼 쉰다(소스 제한 초당 1회). 한 주기가 주기보다 오래 걸리면 호출 간격만 쉬고 다음 주기를 시작한다(주기가 겹치지 않는다).
- **한쪽 원만 실패**(타임아웃, 5xx, 해석 실패)하면 성공한 원의 결과만 발행하고 실패를 `collector_poll_errors_total`로 센다. 두 원이 모두 실패하면 그 주기는 발행하지 않는다. 실패한 원은 다음 주기에 다시 호출한다.
- **429**: 남은 원은 호출하지 않고(제한은 IP 기준) `Retry-After`(초)만큼 쉰다. 헤더가 없거나 읽을 수 없으면 `rate-limit-backoff-ms`(10000), 최대 `rate-limit-max-ms`(60000)로 제한한다. 연속 429에 대한 지수 백오프는 P1에서는 두지 않는다. 429를 반복하면 IP가 제한될 수 있으므로 반복되면 백오프를 추가한다.
- 같은 위치가 다음 폴링에 또 오는 것은 정상이다(`ts_event_ms`가 같음). 중복 제거는 processor가 한다(collector가 제거하지 않는다).

#### 9.2.2 adsb.lol 어댑터 (예비 라이브 소스)
- `GET https://api.adsb.lol/v2/point/{lat}/{lon}/{radius_nm}`. 응답 형태가 adsb.fi v3와 같아 **같은 파서**를 쓴다. `source` = `adsb_lol`.
- 공식 문서 기준 하루 500회 한도이고(저장소 README는 "제한 없음"으로 서로 다르다), 초과 시 429 + `Retry-After`. 평시 상시 폴링은 하지 않고 adsb.fi 장애 시 전환용으로 둔다.

#### 9.2.3 리플레이 (과거 데이터 재생)
collector 밖의 **가짜 소스 서버**(별도 저장소, Python)가 adsb.fi와 같은 응답(`{"ac":[...],"now":ms,"total":N}`)을 돌려준다. collector는 코드 경로를 바꾸지 않고 `collector.source=replay`, `collector.adsb.base-url=<서버 주소>`만 설정한다(D20). 어댑터, 파서, 병합, 429·타임아웃 처리를 라이브와 같은 경로로 통과한다.

- 서버는 요청의 `lat`/`lon`/`dist`로 원 안의 항공기만 돌려준다(원 두 개 호출을 그대로 받는다).
- 서버는 설정으로 지연, 429(`Retry-After`), 5xx를 낼 수 있다(소스 장애 재현).
- 평소 확인은 실제 데이터로 하고, 부하가 필요하면 서버가 합성 항공기를 추가한다. 응답 하나에 항공기당 점이 하나뿐이고 `call-gap-ms`가 1000 이상이므로 초당 수만 건에는 못 미칠 수 있다. 최대 속도 측정용 Kafka 직접 발행 도구를 둘지는 P4에서 정한다.

- **원본 데이터**: adsb.lol 과거 기록(GitHub `globe_history_<연도>` releases, 하루·서버별 1릴리스, 하루 약 3.8GB가 `.tar.aa`, `.tar.ab` 두 조각, ODbL 1.0). 합쳐서 풀면 `traces/xx/trace_full_<hex>.json`(gzip JSON, 항공기 한 대의 하루 항적). 파일 이름과 크기는 릴리스에서 확인한다.
- **준비 스크립트** 별도 저장소의 스크립트(Python): 릴리스를 받아 풀고, 한국 박스로 거르고, 아래 규칙으로 변환해 **시간순 정렬된 `AircraftReport` JSONL**(`format=report_jsonl`)로 쓴다. 한국 구간은 하루 약 102만 점이다.
- trace 점 → AircraftReport (점은 14칸 배열):

| 원본 | → AircraftReport |
|---|---|
| 파일 `icao` | icao24 |
| `timestamp`, 점 0번(초 오프셋) | ts_event_ms = `round((timestamp + offset)*1000)` |
| 1, 2번 | lat, lon |
| 3번 | alt_baro_ft (숫자). `"ground"`면 생략하고 `on_ground=true`. **6번 플래그에 8이 켜져 있으면 기하 고도**이므로 `alt_geom_ft`에 넣고 `alt_baro_ft`는 생략 |
| 4번, 5번 | gs_kt, track_deg (`"ground"`일 때 5번은 기수 방위) |
| 7번 | vrate_fpm (플래그 4면 기하 수직속도) |
| 8번 객체 | callsign(`flight`), squawk. 점의 25%에만 있어 **직전 값을 이어받아 채운다** |
| 파일 `r` | registration (파일의 약 82%에만 있음) |
| 9번 | sig_type |

  플래그: 1=오래된 위치, 2=새 구간 시작, 4=수직속도가 기하, 8=고도가 기하.
- 재생: 서버가 JSONL을 읽어 시뮬레이션 시각 `T`를 `T = 시작 시각 + 실제 경과 시간 × 배속`으로 계산한다(요청 횟수와 무관하고 collector의 주기 설정과 429 대기를 그대로 반영한다). 응답의 `now = T`, 각 항공기는 `ts ≤ T`인 가장 최근 점이며 `seen_pos = (T − ts)/1000`이다. `source=replay`이면 collector는 `ts_ingest_ms`를 응답의 `now`로 정하므로 `ts_event_ms ≤ ts_ingest_ms`가 항상 성립한다. 같은 점이 연속 응답에 나오는 것은 라이브와 같다(9.2.1).
- 응답에서 `seen_pos`가 상한(`--max-seen-pos-sec`, 기본 60, D18 실측 최대 약 60초)을 넘는 항공기는 제외한다(항적이 끝난 항공기가 계속 응답에 남지 않게 한다).
- **배속 제한**: 폴링 사이 시뮬레이션 간격은 `주기 × 배속`이다. 이 값이 `stale.signal-lost-ms`(300초)를 넘으면 정상 항공기가 `SIGNAL_LOST`로 보이므로 `주기 × 배속`이 300초 미만이 되도록 `collector.adsb.poll-interval-ms`를 줄인다. 한 주기는 원 두 개와 `call-gap-ms` 때문에 약 2.5초 아래로 내릴 수 없어 100배속은 경계에 있다. 이 경우 원을 하나만 쓰는 설정으로 측정한다.
- 서버는 JSONL을 스트리밍으로 읽는다(파일 전체를 메모리에 올리지 않는다).
- **오염 주입(Chaos) 옵션**(검증용, 기본 0, 서버 옵션):
  - `--dup-rate=0.02` : 해당 비율만큼 **다음 주기에** 직전에 보낸 점을 다시 응답에 담는다 → `processor_duplicates_total`
  - `--late-rate=0.01 --late-sec=30` : 해당 비율을 더 새 점을 보낸 **다음 주기에** 지정 초만큼 늦은 점으로 담는다 → `processor_late_total{outcome}`
  - `--glitch-rate=0.001` : 아래 종류를 섞어 담는다.
    - `(0,0)`, 위도 범위 초과 → collector에서 `out_of_bbox`로 폐기되므로 `collector_dropped_total` 증가분으로 비교
    - 잘못된 icao24 → collector에서 `invalid_icao24`로 폐기되므로 `collector_dropped_total` 증가분으로 비교
    - bbox 안 순간이동 좌표 → processor `IMPLIED_SPEED_TOO_HIGH`, `processor_dropped_total` 증가분으로 비교
  - collector는 한 주기에서 `icao24`당 `ts_event_ms`가 가장 큰 1건만 남기므로(`ReportMerger`), 같은 응답이나 같은 주기에 담은 중복·늦은 점은 processor까지 가지 않는다. 그래서 위처럼 주기를 나누어 담는다.
  - 주입은 관측을 추가하지 않고 그 주기의 현재 점을 **대신해** 이전 관측을 내보낸다. 그래서 주입 실행의 `processor_records_in_total`은 기준 실행과 거의 같고, 중복 증가분은 주입 건수보다 작아진다(13장 P3 DoD, D38).
  - 한 주기의 주입 선택은 항공기별로 저장해 원 두 개의 응답에 같은 값으로 담고, 주입 건수는 항공기당 1건으로 센다. 중복과 늦은 점은 이전 주기 관측이 있는 항공기에서 고른다.
  - 주입한 점에는 `seen_pos` 상한(`--max-seen-pos-sec`)이 적용되지 않는다(상한은 주입 전에 적용한다).
  - 주입 건수는 서버가 **응답에 실제로 담아 보낸 것만** 세어 지표 `replay_injected_total{kind}`로 노출한다. 같은 점을 다시 폴링하면 자연 중복도 생기므로, 검증은 주입 없는 기준 실행 대비 증가분으로 비교한다.
- 라이브 소스와 **동시에** 실행하지 않는다(상태를 오염시킴). 소스는 하나만 켠다.

#### 9.2.4 메트릭
`collector_reports_emitted_total{source}`(발행 요청 건수), `collector_dropped_total{reason}`(제외 건수, reason은 `out_of_bbox` `no_position` `invalid_icao24` `non_icao_address`), `collector_poll_errors_total{source}`(실패한 원의 수), `collector_rate_limited_total{source}`(429 횟수), `collector_poll_duration_seconds`(한 주기 시간). 오염 주입 건수는 collector가 아니라 가짜 소스 서버가 `replay_injected_total{kind}`로 노출한다(9.2.3).

#### 9.2.5 OpenSky 어댑터 (예약, 어댑터는 아직 만들지 않는다 — D17)
`SourceAdapter` 포트만 있고 구현체는 없다. 출처 충돌 시험(검증 시나리오)이나 P4 이후 필요할 때 추가한다. 추가 시 참고할 사항(공식 문서 기준, 직접 호출로 검증하지 않음):
- 호출: `GET https://opensky-network.org/api/states/all?lamin=33&lomin=124&lamax=39&lomax=132`. 인증은 OAuth2 client credentials(토큰 30분, 토큰 엔드포인트 `https://auth.opensky-network.org/auth/realms/opensky-network/protocol/openid-connect/token`).
- 한도: 일반 사용자 하루 4,000크레딧. 한국 박스(48 제곱도)는 호출당 2크레딧이므로 60초 간격이면 하루 2,880크레딧. 429 시 `X-Rate-Limit-Retry-After-Seconds`.
- 응답 `states`는 18칸 배열의 배열. 인덱스: 0 icao24, 1 callsign, 3 time_position(초, null 가능), 4 last_contact, 5 lon, 6 lat, 7 baro_altitude(m), 8 on_ground, 9 velocity(m/s), 10 true_track, 11 vertical_rate(m/s), 13 geo_altitude(m), 14 squawk.
- 변환: 고도 m×3.28084, 속도 m/s×1.943844, 수직속도 m/s×196.850394(반올림), 시각 초×1000. `source` = `opensky`.

### 9.3 processor

**책임**: `aircraft.raw`를 검증, 중복 제거, 상태 갱신하고 `aircraft.clean`, `aircraft.state`, `aircraft.events`, `aircraft.dlq`로 출력한다.

#### 9.3.1 토폴로지 (Processor API)

```
Source(aircraft.raw)
  └─> Processor "track-processor"  (StateStore: "track-ctx")
        ├─> Sink aircraft.clean
        ├─> Sink aircraft.state
        ├─> Sink aircraft.events
        └─> Sink aircraft.dlq
```

- `track-ctx`: `KeyValueStore<String, byte[]>`(영속, changelog 활성). 키는 icao24, 값은 `TrackContext`를 JSON으로 직렬화한 바이트.
- 다중 출력은 `context.forward(record, "<childName>")`로 한다.
- `aircraft.raw`는 값을 `String`으로 읽고 프로세서 안에서 `AircraftReport`로 파싱한다. 값이 null이거나 JSON 파싱이 안 되면 DLQ `PARSE_ERROR`로 보낸다(스트림을 죽이지 않는다). 원본 값은 DLQ 봉투에 그대로 남긴다.
- `track-ctx` 값을 읽을 수 없으면 DLQ `INTERNAL_ERROR`로 보내고, 저장된 값은 덮어쓰지 않는다. 처리는 다음 레코드로 이어진다.

#### 9.3.2 TrackContext (저장 상태, 내부 전용)

| 필드                                            | 설명                        |
|-----------------------------------------------|---------------------------|
| lastTsEventMs                                 | 마지막으로 **상태에 반영한** 점의 시각   |
| lastLat, lastLon, lastOnGround                | 직전 반영 점                   |
| lastSeenStreamMs                              | 마지막 수신의 stream time (정리용) |
| firstSeenMs                                   | 최초 관측                     |
| teleportStreak, teleportCandidate             | 순간이동 후보 연속 횟수와 후보 점       |
| inAirportIcao                                 | 현재 공항 구역                  |
| squawk, rapidDescentActive, signalLostEmitted, tombstoneEmitted | 이벤트·tombstone 중복 방지 |
| lastCallsign, lastCallsignTsMs                | 마지막으로 실제 받은 편명과 그 `ts_event_ms` (D19) |
| lastRegistration                              | 마지막으로 받은 등록번호 (D19)      |

#### 9.3.3 처리 알고리즘 (레코드 1건)

```
r = 입력 AircraftReport
1. 검증 (아래 9.3.4) → 실패 시 dlq(reason) 후 종료
2. ctx = store.get(icao24) ?: 신규
3. 중복/순서:
   - r.ts_event_ms == ctx.lastTsEventMs  → 중복. 카운트만 증가하고 종료(출력 없음)
   - r.ts_event_ms <  ctx.lastTsEventMs  → 순서 뒤바뀜(늦은 점)
        · lastTsEventMs - r.ts_event_ms > lateness.max-ms → dlq(TOO_LATE) 종료
        · 아니면 clean(late=true) 만 발행하고 종료 (state/ctx 갱신 없음)
4. 순간이동 검사 (ctx에 직전 위치가 있고 dt=Δts_event 가 1초 이상):
   impliedKt = haversineKm(직전, 현재) / 1.852 / (dt/3600000)
   - impliedKt > validation.max-implied-speed-kt:
        teleportStreak++ , candidate 기록
        teleportStreak < consecutive-teleport-limit → dlq(IMPLIED_SPEED_TOO_HIGH) 종료
        teleportStreak >= limit → 기준점을 현재 점으로 재설정(flags에 POS_RESET), streak=0, 계속
   - 아니면 streak=0
5. 플래그/보정:
   - alt_baro_ft 가 [alt-min, alt-max] 밖 → alt_baro_ft 제거 + ALT_SUSPECT
   - gs_kt > speed-max-kt → gs_kt 제거 + SPEED_SUSPECT
   - on_ground 미제공: alt_baro_ft <= 100 이고 gs_kt < 40 이면 true로 추정 + ON_GROUND_INFERRED (고도나 속도가 없거나 조건 밖이면 추정하지 않고 비워 둠. false로 단정하지 않음)
5-1. 식별 정보 유지(D19):
   - r.callsign 이 있으면 lastCallsign, lastCallsignTsMs(= r.ts_event_ms) 갱신
   - 없고 lastCallsign 이 있고 r.ts_event_ms - lastCallsignTsMs <= ctx.callsign-carry-ms 이면 lastCallsign 으로 채움 (시각은 갱신 안 함)
   - r.registration 이 있으면 lastRegistration 갱신, 없으면 lastRegistration 으로 채움
   - 채운 값은 events, clean(late=false), state 에 적용. late 경로와 DLQ·중복은 저장 값을 바꾸지 않고 채우지 않음
6. 파생: phase (9.3.5)
7. 이벤트 판정 (9.3.7) → events 발행
8. ctx 갱신(`signalLostEmitted`, `tombstoneEmitted`는 false) 후 store.put
9. clean(late=false) 발행, state 발행 (같은 내용, 키 icao24)
```

- 출력 레코드의 타임스탬프는 입력 레코드의 타임스탬프를 유지한다. 헤더 `emit_wall_ms`, `schema_version`은 입력에서 복사한다.

#### 9.3.4 검증 규칙

| 검사                                            | 실패 처리                                         |
|-----------------------------------------------|-----------------------------------------------|
| icao24가 정규식 불일치                               | DLQ `INVALID_ICAO24`                          |
| lat∉[-90,90] 또는 lon∉[-180,180]                | DLQ `LAT_LON_RANGE`                           |
| \|lat\|<0.001 이고 \|lon\|<0.001                | DLQ `NULL_ISLAND`                             |
| `ts_event_ms > ts_ingest_ms + future-skew-ms` | DLQ `FUTURE_TIMESTAMP`                        |
| 순간이동(9.3.3의 4)                                | DLQ `IMPLIED_SPEED_TOO_HIGH` (연속 3회면 기준점 재설정) |
| 고도/속도 범위 밖                                    | **폐기하지 않고** 값 제거 + 플래그                        |

#### 9.3.5 phase 판정

`on_ground` → `GROUND`; 아니면 `vrate_fpm > 500` → `CLIMB`; `< -500` → `DESCENT`; 아니면 `alt_baro_ft >= 18000` → `CRUISE`; 그
외 `LEVEL`; 필요한 값이 없으면 `UNKNOWN`.

- `on_ground`가 비어 있으면(`null`) 지상으로 보지 않고 아래 순서를 따른다.
- 수직속도가 없으면 `UNKNOWN`이다. 수직속도가 ±500 안인데 `alt_baro_ft`가 없어도 `UNKNOWN`이다.
- 수직속도가 500을 넘거나 -500 미만이면 `alt_baro_ft`가 없어도 `CLIMB`/`DESCENT`이다.

#### 9.3.6 이륙/착륙 이벤트

- **TAKEOFF**(직전 `on_ground=true` → 현재 false): 이벤트 발행. 직전 지상 위치에서 `AirportIndex.nearest(…, takeoff-airport-match-km)` 안에
  공항이 있으면 `airport_icao`와 `details.airport_match_km`에 기록, 없으면 생략(NULL).
- **LANDING**(직전 false → 현재 true): 동일하게 `landing-airport-match-km` 기준.
- 비행 구간(flight) 모델과 출발/도착 공항 추정은 두지 않는다. 이륙/착륙은 이벤트로만 기록한다.
- 신호가 `ctx.retention-ms`(30분)를 넘어 끊기면 ctx를 삭제한다. 이후 재등장하면 신규로 시작한다.

#### 9.3.7 이벤트 판정

- 공항 구역: `AirportIndex`의 공항에서 `geofence.enter-km`(15) 이내이고 `alt_baro_ft <= geofence.alt-max-ft`(10000)이면 진입.
  이탈은 `geofence.exit-km`(20) 초과(**히스테리시스**로 경계 떨림 방지). 전환 시 `AIRPORT_ENTER`/`AIRPORT_EXIT`.
- `EMERGENCY_SQUAWK`: squawk가 {7500,7600,7700}이 아니었다가 해당 값이 되는 시점.
- `RAPID_DESCENT`: `vrate_fpm <= -6000` 이고 `alt_baro_ft > 2000` 이고 `rapidDescentActive=false` → 발행 후
  true. `vrate_fpm > -3000`이 되면 false.
- `event_id`는 6.3의 결정적 규칙을 따른다.

#### 9.3.8 주기 작업 (펑추에이터, **STREAM_TIME**, 30초 간격)

store 전체를 순회:

- `lastSeenStreamMs`가 `signal-lost-ms`(5분) 지났고 비행 중(`on_ground=false`)이며 `signalLostEmitted=false` → `SIGNAL_LOST` 이벤트
  발행, 플래그 설정. 이 이벤트의 `callsign`은 `lastCallsign`이 있고 `lastTsEventMs - lastCallsignTsMs <= ctx.callsign-carry-ms`일 때만 `lastCallsign`을 쓴다(D19).
- `tombstone-ms`(10분) 지났고 `tombstoneEmitted=false` → `aircraft.state`에 **tombstone**(키=icao24, 값=null) 발행, 플래그 설정. 헤더는 `schema_version`만 붙인다. 발행할 때 `lastCallsign`, `lastCallsignTsMs`, `lastRegistration`을 비운다(D19).
- `ctx.retention-ms`(30분) 지남 → `store.delete`. 이때 `tombstoneEmitted=false`이면(주기 사이에 `tombstone-ms`와 `ctx.retention-ms`를 한꺼번에 넘긴 경우) tombstone을 먼저 발행한 뒤 같은 순회에서 삭제한다.
- 순회 중에는 store를 수정하지 않는다. 대상을 모은 뒤 순회가 끝나고 처리한다. 읽을 수 없는 ctx는 건너뛰므로 정리되지 않는다.
- 판정은 `lastSeenStreamMs`와 현재 stream time의 차이가 기준 이상(`>=`)인지로 한다. stream time은 파티션(태스크)별로 진행한다.
- 규모 가정(최대 약 2만 키)에서 전체 순회는 허용한다.
- 주의: stream time은 새 레코드가 들어와야 진행한다. 입력이 멈추면 정리도 멈춘다(허용).

#### 9.3.9 설정 키 (`processor.*`, 기본값)

| 키                                                   | 기본                           |
|-----------------------------------------------------|------------------------------|
| validation.max-implied-speed-kt                     | 1800                         |
| validation.consecutive-teleport-limit               | 3                            |
| validation.alt-min-ft / alt-max-ft                  | -1500 / 60000                |
| validation.speed-max-kt                             | 1500                         |
| validation.future-skew-ms                           | 5000                         |
| validation.max-ingest-jump-ms                       | 86400000                     |
| lateness.max-ms                                     | 600000                       |
| stale.signal-lost-ms                                | 300000                       |
| stale.tombstone-ms                                  | 600000                       |
| ctx.retention-ms                                    | 1800000                      |
| ctx.callsign-carry-ms                               | 600000                       |
| punctuate.interval-ms                               | 30000                        |
| geofence.enter-km / exit-km / alt-max-ft            | 15 / 20 / 10000              |
| takeoff-airport-match-km / landing-airport-match-km | 10 / 10                      |
| phase.climb-fpm / descent-fpm / cruise-alt-ft       | 500 / -500 / 18000           |
| event.rapid-descent-fpm                             | -6000                        |
| static.airports-csv                                 | `../infra/data/airports.csv` |

#### 9.3.10 메트릭

`processor_records_in_total`, `processor_dropped_total{reason}`, `processor_duplicates_total`, `processor_late_total{outcome=clean|too_late}`, `processor_events_total{type}`, `processor_tombstones_total`, `processor_ingest_clamped_total`, `processor_store_size`(
게이지, 태스크별로 주기 작업 때 순회하며 센 키 수(삭제 후 남은 수)의 합. 다음 주기 작업 전까지는 갱신되지 않는다), 종단 지연 히스토그램 `pipeline_e2e_latency_seconds{stage="processor"}`.

### 9.4 sink

#### 9.4.1 sink-redis (`aircraft.state` → Redis)

Redis 키:
| 키 | 타입 | 내용 |
|---|---|---|
| `ac:{icao24}` | Hash | AircraftState의 모든 필드를 문자열로(`flags`는 쉼표 구분) |
| `geo:aircraft` | GEO(ZSET) | 멤버=icao24 (|lat|>85 또는 |lon|>180 이면 GEO 추가 생략) |
| `seen:aircraft` | ZSET | 멤버=icao24, 점수=`ts_event_ms` |

- 업서트는 **Lua 스크립트로 원자 처리**: 저장된 `ts_event_ms`보다 **큰 경우에만** 덮어쓴다(과거 값 역전 방지, 멱등).

```lua
-- KEYS[1]=ac:{icao24}, KEYS[2]=geo:aircraft, KEYS[3]=seen:aircraft
-- ARGV[1]=ts, ARGV[2]=icao24, ARGV[3]=lon, ARGV[4]=lat, ARGV[5]=geoFlag(1/0), ARGV[6..]=field,value,...
local cur = redis.call('HGET', KEYS[1], 'ts_event_ms')
if cur and tonumber(cur) >= tonumber(ARGV[1]) then return 0 end
redis.call('DEL', KEYS[1])  -- 이번 상태에 없는 필드를 남기지 않는다(D19)
redis.call('HSET', KEYS[1], unpack(ARGV, 6))
if ARGV[5] == '1' then
  redis.call('GEOADD', KEYS[2], ARGV[3], ARGV[4], ARGV[2])
else
  redis.call('ZREM', KEYS[2], ARGV[2])
end
redis.call('ZADD', KEYS[3], ARGV[1], ARGV[2])
return 1
```

- **tombstone**(값 null) 수신 시 `DEL ac:{icao24}`, `ZREM geo:aircraft`, `ZREM seen:aircraft`.
- 파이프라이닝/배치 처리 후 오프셋 커밋.
- 처리할 수 없는 메시지는 `aircraft.dlq`로 보내고(해석 문제 `PARSE_ERROR`, key 문제 `INVALID_ICAO24`), Redis 쓰기와 DLQ 발행 실패는 성공할 때까지 재시도한다(D23).

#### 9.4.2 sink-mysql

- **`aircraft.clean` → `track_points`**, **`aircraft.events` → `flight_events`**. 스키마는 `infra/mysql/init/01_schema.sql`(
  단일 출처)와 `DB-GUIDE.md`를 따른다.
- 시각은 모두 BIGINT epoch ms(UTC). `track_points` PK `(icao24, ts_event_ms)`, 일 단위 RANGE 파티션 + `pmax` 안전
  파티션. `flight_events`는 파티션 없음(PK `event_id`).
- 배치 INSERT: **5,000건 또는 1초** 중 먼저 도달하는 쪽(`sink.mysql.batch-size`, `batch-interval-ms`). 건건이 INSERT 금지.
  JDBC `rewriteBatchedStatements=true`.
- SQL은 MyBatis 매퍼 XML(`resources/mapper`)에 둔다(D24).
- **처리할 수 없는 레코드**: key가 없거나, 값을 해석할 수 없거나(`icao24`·`source`가 없는 `aircraft.clean` 값, `event_id`가 없는 `aircraft.events` 값 포함), key와 값의 `icao24`가 다르면 저장하지 않고 `aircraft.dlq`로 보낸다. 사유는 해석 문제는 `PARSE_ERROR`, key 문제는 `INVALID_ICAO24`이고 `detail`(`parse_error`, `no_key`, `key_mismatch`)로 구분한다. 나머지 레코드는 같은 배치에서 저장한다.
- **멱등**: `INSERT … ON DUPLICATE KEY UPDATE icao24=icao24`(track_points), `… ON DUPLICATE KEY UPDATE event_id=event_id`(
  flight_events). 같은 배치를 두 번 넣어도 행 수가 같아야 한다.
- INSERT 성공 후에만 오프셋 커밋. 실패 시 재시도(지수 백오프), 계속 실패하면 컨슈머 일시정지 후 알람 메트릭.
- `PartitionManager`(스케줄러): 매일 앞으로 **7일치** 파티션이 있도록 `REORGANIZE PARTITION pmax`로 추가하고, **30일**이 지난 파티션은 `DROP PARTITION`
  한다. 시작 직후 1회, 이후 매일 00:05 UTC에 실행한다. 이미 있는 파티션은 건너뛰고, 중간에 빈 날이 있어도 마지막 파티션 다음 날부터 이어서 추가한다. 삭제 대상은 `pYYYYMMDD` 형식뿐이다. 실패하면 `sink_partition_errors_total`을 올리고 로그만 남긴다(실패해도 `pmax` 때문에 INSERT는 계속 성공, D36).
- 컬럼 매핑: `flags`(string[])는 쉼표로 이은 문자열(`VARCHAR(64)`), `on_ground`는 TINYINT(1)(미제공 시 NULL), `event.details`는 JSON.
- 저장소는 `TrackPointWriter`/`EventWriter` 포트 뒤에 둔다. 저장소 교체 시 어댑터만 바꾸면 되도록 하기 위함이다. P4에서 INSERT 지연, lag, 조회 지연을 측정해 기록한다.

#### 9.4.4 메트릭

`sink_batch_size{sink}`, `sink_write_latency_seconds{sink}`, `sink_write_errors_total{sink}`, `sink_records_total{sink}`, `sink_records_skipped_total{sink,reason}`(reason: `parse_error`, `no_key`, `key_mismatch`), `sink_partition_errors_total`(PartitionManager 실패 횟수, D36).

### 9.5 api

#### 9.5.1 구성

- `server.address=127.0.0.1`(로컬 전용), 포트 8080. 정적 파일은 제공하지 않는다(프론트는 `scope1090-fe`, D31).
- 스타트업 시 `aircraft.state`를 **earliest부터** 읽어 메모리 인덱스(`LiveIndex`)를 구축한다. 최신 오프셋까지 따라잡기 전에는 `/actuator/health/readiness`가
  DOWN, WebSocket 구독은 거부(`NOT_READY`).
- 반영할 수 없는 레코드는 로그를 남기고 건너뛰며 DLQ로 보내지 않는다(D25).
- REST의 bbox 조회는 **Redis**를, WebSocket은 **메모리 인덱스**를 사용한다(읽기 경로 역할 분리).
- `stream_now_ms` = 지금까지 본 최대 `ts_ingest_ms`.

#### 9.5.2 REST API (`/api/v1`)

공통 오류 형식과 코드:

```json
{
  "error": {
    "code": "INVALID_PARAMETER",
    "message": "min_lat must be between -90 and 90",
    "details": {
      "param": "min_lat"
    }
  }
}
```

| HTTP | code                                |
|------|-------------------------------------|
| 400  | `INVALID_PARAMETER`, `INVALID_BBOX` |
| 401  | `INVALID_CREDENTIALS`, `UNAUTHORIZED`, `INVALID_REFRESH_TOKEN` |
| 403  | `FORBIDDEN` (P6)                    |
| 404  | `NOT_FOUND`                         |
| 409  | `EMAIL_ALREADY_EXISTS`, `ALREADY_WATCHED`, `WATCH_LIMIT_EXCEEDED` (P6) |
| 503  | `NOT_READY`, `UPSTREAM_UNAVAILABLE` |
| 429  | `RATE_LIMITED` (Agent 호출 한도, 로그인·탈퇴 시도 한도)  |
| 500  | `INTERNAL_ERROR`                    |

**1) `GET /api/v1/aircraft`** 영역 내 현재 항공기

- 쿼리: `min_lat, min_lon, max_lat, max_lon`(필수), `min_alt_ft`(선택), `limit`(기본 1000, 최대 5000)
- 구현: Redis `GEOSEARCH geo:aircraft FROMLONLAT {cx} {cy} BYBOX {w} {h} km`(`{w}`, `{h}`는 bbox 전체를 덮는 크기, `COUNT` 없음) → 결과 icao24를
  파이프라인으로 `HGETALL` → 정확한 bbox/고도로 재필터 → bbox 중심에서 가까운 순으로 `limit`건. 날짜변경선(`min_lon > max_lon`)은 두 영역으로 나눠 조회 후 합친다.
- `truncated`는 조건에 맞는 건수가 `limit`을 넘으면 `true`, `count`는 응답에 담은 건수다.
- `min_alt_ft`는 정수만 받고 `alt_baro_ft`와 비교하며, 지정하면(0 포함) `alt_baro_ft`가 없는 항공기는 제외한다. WebSocket 구독도 같다.
- Redis 상태를 복원할 수 없는 항공기(필수 필드 누락, 잘못된 값, 해시가 아닌 키)는 error 로그를 남기고 목록에서 제외한다. `GEOSEARCH` 후보로 읽은 상태가 하나도 복원되지 않으면 500 `INTERNAL_ERROR`다(D29).

```json
{
  "stream_now_ms": 1765595003000,
  "count": 2,
  "truncated": false,
  "aircraft": [
    {
      "icao24": "71be12",
      "callsign": "KAL123",
      "lat": 37.46,
      "lon": 126.44,
      "alt_baro_ft": 12000,
      "gs_kt": 280.5,
      "track_deg": 91.2,
      "vrate_fpm": -800,
      "on_ground": false,
      "phase": "DESCENT",
      "ts_event_ms": 1765595000000,
      "age_sec": 3,
      "stale": false,
      "quality": "OK"
    }
  ]
}
```

**2) `GET /api/v1/aircraft/{icao24}`** 상세 = 현재 상태(Redis). 감싸지 않은 `AircraftView` 1건. 없으면 404.

1), 2) 공통 (D27):
- 상태 복원 전이거나 `stream_now_ms`가 없으면 503 `NOT_READY`, Redis 조회 실패는 503 `UPSTREAM_UNAVAILABLE`.
- 필수 좌표 누락, 숫자가 아닌 값, 범위 밖 좌표, 범위 밖 `limit`, 형식이 틀린 `icao24`는 400 `INVALID_PARAMETER`. `min_lat > max_lat`는 400 `INVALID_BBOX`.
- `age_sec`은 초 단위 정수(소수 버림)이며 음수면 0.

**3) `GET /api/v1/aircraft/{icao24}/track`** 항적

- 쿼리: `from_ms`(기본 `to_ms`의 6시간 전), `to_ms`(기본 `stream_now_ms`), `max_points`(기본 2000, 2~10000), `simplify`(기본 true). `to_ms`를 생략했는데 상태 복원 전이면 503 `NOT_READY`다(D32).
- 기록이 없는 항공기도 200이고 `original_count`는 0, `segments`는 빈 배열이다. `simplified`는 점이 `max_points`를 넘어 실제로 줄였을 때만 `true`이고, `simplify=false`이면 전부 돌려준다.
- `from_ms > to_ms`, 음수 시각, 정수가 아닌 값, 범위를 벗어난 `max_points`, `true`/`false`가 아닌 `simplify`, 형식이 틀린 `icao24`는 400 `INVALID_PARAMETER`, MySQL 조회 실패는 503 `UPSTREAM_UNAVAILABLE`이다.
- **조회 범위 상한 24시간**(D14): `to_ms - from_ms > api.track.max-range-hours(24)h` 이면
  400 `INVALID_PARAMETER`(`details.param="from_ms"`).
- 구현: MySQL `track_points`에서 `late` 포함 전부 조회(`WHERE icao24=? AND ts_event_ms BETWEEN ? AND ? ORDER BY ts_event_ms`, PK
  범위 스캔) → `simplify=true`면 Douglas-Peucker로 `max_points` 이하로 축소(허용 오차는 점 수에 맞춰 이분 탐색). 날짜변경선을 넘는 구간은 선분을 끊어 `segments`로
  분리한다. 시간 공백 기준으로는 나누지 않는다(D32).

```json
{
  "icao24": "71be12",
  "from_ms": ...,
  "to_ms": ...,
  "original_count": 5321,
  "simplified": true,
  "segments": [
    [
      {
        "ts_event_ms": ...,
        "lat": ...,
        "lon": ...,
        "alt_baro_ft": ...,
        "gs_kt": ...,
        "track_deg": ...
      }
    ]
  ]
}
```

**4) `GET /api/v1/aircraft/search?q=`** 현재 추적 중인 항공기 검색 (경로가 `/aircraft/{icao24}`와 겹치므로 리터럴 경로 `search`가 우선 매칭되는지 컨트롤러
테스트로 확인한다)

- `q`는 2~8자. 콜사인 접두 일치, icao24 접두 일치(대소문자 무시, 공백은 자르지 않음). 최대 20건이고 20건을 넘으면 icao24 사전순 앞 20건이다. 메모리 인덱스를 선형 스캔(≤2만 건 가정).
- 응답: `{"stream_now_ms", "count", "aircraft": [AircraftView...]}`. `q`가 없거나 길이가 맞지 않으면 400 `INVALID_PARAMETER`(`details.param="q"`), 상태 복원 전이면 503 `NOT_READY`(D33).

**5) `GET /api/v1/events`**

- 쿼리: `type`, `icao24`, `airport`, `from_ms`, `to_ms`, `limit`(기본 100, 1~1000). 모두 선택이고 AND로 합친다. `from_ms`, `to_ms`는 양끝 포함이며 주지 않으면 기간 제한 없이 최신 `limit`건이다. `ts_event_ms` 최신순(같으면 `event_id` 역순). `flight_events` 조회(MySQL).
- 응답: `{"stream_now_ms", "count", "events": [...]}`. 이벤트 필드는 `event_id`, `type`, `icao24`, `callsign`, `ts_event_ms`, `lat`, `lon`, `airport_icao`, `details`이고 값이 없는 필드는 뺀다. 이벤트가 없으면 200과 빈 `events`다.
- `type`(`EventType` 값), `icao24`(`^[0-9a-f]{6}$`), `airport`(`^[A-Z]{4}$`), 시각, `limit`이 잘못되면 400 `INVALID_PARAMETER`, 상태 복원 전이면 503 `NOT_READY`, MySQL 조회 실패는 503 `UPSTREAM_UNAVAILABLE`(D34).

**6) `GET /api/v1/airports/{icao}/traffic`**

- 쿼리: `window_min`(기본 60, 1~1440). 경로의 `icao`는 `^[A-Z]{4}$`
- 응답: 구역 내 현재 항공기(메모리 인덱스, 반경 `geofence.enter-km`), 최근 `TAKEOFF`/`LANDING` 이벤트 목록(해당 공항 `airport_icao`), 집계 건수. 공항
  좌표는 `AirportIndex`.
- 응답: `{"stream_now_ms", "airport": {"icao","name","lat","lon"}, "window_min", "counts": {"aircraft","takeoff","landing"}, "aircraft": [AircraftView...], "events": [...]}`. `aircraft`는 고도를 보지 않고 공항에서 가까운 순(같으면 `icao24` 순)이다. `events`는 `stream_now_ms - window_min` 이후의 `TAKEOFF`, `LANDING`을 종류마다 최대 1000건 조회해 최신순으로 합치므로, 창 안에 1000건을 넘으면 `counts`가 잘린다.
- 잘못된 `icao`·`window_min`은 400 `INVALID_PARAMETER`, 없는 공항은 404 `NOT_FOUND`, 상태 복원 전은 503 `NOT_READY`다. 공항 CSV(`static.airports-csv`)를 읽을 수 없으면 기동은 하고 이 API만 503 `UPSTREAM_UNAVAILABLE`이다(D35).

**7) `GET /api/v1/status`** 파이프라인 상태: `ready`(인덱스 준비 여부), `stream_now_ms`, `count`(추적 항공기 수), `last_state_elapsed_ms`(마지막 상태 수신 후 경과, 벽시계). 준비 전에도 200이며, 값이 없는 필드는 생략한다(D26).

운영: `/actuator/health`, `/actuator/prometheus`.

#### 9.5.3 WebSocket — `ws://localhost:8080/ws/aircraft`

**클라이언트 → 서버**

```json
{
  "type": "subscribe",
  "bbox": {
    "min_lat": 33,
    "min_lon": 124,
    "max_lat": 39,
    "max_lon": 132
  },
  "min_alt_ft": null,
  "max_results": 2000
}
{
  "type": "unsubscribe"
}
{
  "type": "ping"
}
```

- `subscribe`는 이전 구독을 **교체**한다. `max_results` 기본 2000, 상한 3000.
- bbox 검증 실패(누락, 숫자가 아닌 좌표, 범위 밖 좌표, `min_lat > max_lat`) 시 `INVALID_BBOX`, 범위 밖 `max_results`, 정수가 아닌 `min_alt_ft`, 해석할 수 없는 메시지, 알 수 없는 `type`은 `INVALID_PARAMETER`(D28).
- 상태 복원 전이거나 `stream_now_ms`가 없으면 `subscribe`에 `NOT_READY`.
- `error`를 보낼 때 연결과 기존 구독은 유지한다. `unsubscribe`에는 응답하지 않는다.

**서버 → 클라이언트**

```json
{
  "type": "snapshot",
  "seq": 1,
  "stream_now_ms": 1765595003000,
  "truncated": false,
  "aircraft": [
    AircraftView...
  ]
}
{
  "type": "delta",
  "seq": 2,
  "stream_now_ms": 1765595004000,
  "upsert": [
    AircraftView...
  ],
  "remove": [
    "71be12"
  ]
}
{
  "type": "error",
  "code": "NOT_READY",
  "message": "index warming up"
}
{
  "type": "pong"
}
```

- `subscribe` 직후 `snapshot` 1회. 이후 **1초마다**(`api.ws.flush-interval-ms=1000`) 변경이 있을 때만 `delta`를 보낸다.
- `seq`는 세션 내 단조 증가하며 재구독하거나 구독을 해제해도 초기화하지 않는다. 클라이언트는 갭을 감지하면 재구독한다.

**서버 구현 규칙**

- **격자 인덱스**: 2°×2° 셀. `cellId = floor((lat+90)/2) * 180 + floor((lon+180)/2)`. 셀 → 항공기 집합(`Map<Long, Set<String>>`),
  셀 → 구독 세션 집합. bbox는 걸치는 셀 집합으로 변환(날짜변경선은 둘로 분할).
- 세션은 `visible: Set<icao24>`와 `pending: LinkedHashMap<icao24, 변경>`을 가진다.
- 상태 업데이트 처리: 항공기의 이전 셀/새 셀 구독 세션이 후보이다. 후보 세션마다 정확한 bbox/고도 포함 여부를 판정해, 포함이면 `pending upsert` + `visible 추가`,
  비포함이고 `visible`에 있으면 `pending remove` + `visible 제거`. tombstone이면 `visible` 보유 세션에 remove.
- 같은 항공기의 pending 변경은 **마지막 값만** 유지(자연스러운 합치기)한다.
- 느린 클라이언트: `snapshot`·`delta` 송신이 5초(`api.ws.send-time-limit-ms`) 이상 끝나지 않거나 송신 버퍼가 `api.ws.buffer-size-limit-bytes`를 넘으면 세션을 종료한다(`api_ws_slow_closed_total`). flush 주기마다 확인하므로 종료는 5~6초 사이다(D30).
- 허용 출처: `api.ws.allowed-origin-patterns`(기본 `http://localhost:*`, `http://127.0.0.1:*`). 그 밖의 `Origin`은 403이다(D30).
- `snapshot`은 `max_results` 초과 시 `truncated=true`. 선택 기준은 icao24 사전순으로 고정한다(결정적).
- `delta`: `visible`이 `max_results`이면 새 항공기를 추가하지 않는다. `visible`에 있는 항공기의 upsert와 remove는 계속 보낸다(D28).
- 인스턴스 ID는 시작 시 UUID로 생성해 컨슈머 그룹 ID에 사용한다.

#### 9.5.4 프론트 (`scope1090-fe`)

프론트는 별도 저장소 `scope1090-fe`(D31)에서 개발하며 api는 정적 페이지를 제공하지 않는다. 개발 서버는 `/api`, `/ws`를 api로 프록시한다. 화면은 아래 요구를 만족시킨다.

- 전체 화면 지도, 초기 중심 (36.5, 127.8) 줌 6. MapLibre GL JS + deck.gl(`MapboxOverlay`). 스타일 URL은 쿼리 `?style=`로 교체 가능하며 기본값은
  MapLibre 데모 스타일.
- 지도 `moveend`(300ms 디바운스) 시 현재 bbox로 `subscribe` 전송(`min_alt_ft`는 UI 슬라이더 선택).
- `snapshot`/`delta` 적용 후 `Map<icao24, AircraftView>` 유지. 각 프레임에서 `gs_kt`, `track_deg`로 **위치를 보간(외삽, 최대 10초)** 해 부드럽게
  표시한다.
- 아이콘: 삼각형/비행기 모양 단순 아이콘을 `track_deg`로 회전, `stale`이면 반투명.
- 호버 툴팁(콜사인, 고도, 속도, phase), 클릭 시 `GET /aircraft/{id}`와 `/track`을 호출해 우측 패널과 경로선(PathLayer) 표시. `quality=SUSPECT`는 배지
  표시.
- 상단 검색 입력 → `/aircraft/search`, 결과 선택 시 해당 위치로 이동.
- 하단 상태바: 연결 상태, 표시 대수, `stream_now` 기준 지연, **데이터 출처 표기**.
- 연결이 끊기면 지수 백오프 재연결 후 자동 재구독.

---

## 10. 설정 키 요약 (`application.yml`)

```yaml
# 공통
spring.kafka.bootstrap-servers: localhost:29092
# collector (8081) — 실시간 수집은 한국 항공영역만(D13)
collector:
  source: adsb_fi          # adsb_fi | adsb_lol | replay  (opensky는 예약). replay이면 adsb.base-url을 가짜 소스 서버로
  polling: { enabled: true }   # 시험에서는 false
  bbox: { min-lat: 33, min-lon: 124, max-lat: 39, max-lon: 132 }
  adsb:
    base-url: https://opendata.adsb.fi/api/v3
    poll-interval-ms: 5000
    call-gap-ms: 1200
    rate-limit-backoff-ms: 10000
    rate-limit-max-ms: 60000
    connect-timeout-ms: 3000
    read-timeout-ms: 5000
    circles: [{lat: 36.0, lon: 125.0, nm: 250}, {lat: 36.0, lon: 130.0, nm: 250}]
# processor (8082): 9.3.9 표 참조
# sink (8083)
sink:
  redis: { host: localhost, port: 6379 }
  # mysql.url/username/password는 application-local.yml(커밋하지 않음)에 둔다(D24)
  mysql: { url: "jdbc:mysql://localhost:3306/scope1090_data?rewriteBatchedStatements=true&connectionTimeZone=UTC", batch-size: 5000, batch-interval-ms: 1000, partition: { ahead-days: 7, retention-days: 30 } }
# api (8080)
server.address: 127.0.0.1
api:
  ws: { flush-interval-ms: 1000, send-time-limit-ms: 5000, buffer-size-limit-bytes: 8388608, allowed-origin-patterns: "http://localhost:*,http://127.0.0.1:*" }
  track: { max-range-hours: 24 }
```

---

## 11. 관측성

- 각 앱: `/actuator/health`, `/actuator/prometheus`. Prometheus가 15초 간격으로 수집.
- Grafana 대시보드(`infra/grafana/dashboards`) 필수 패널: 토픽별 처리량(msg/s), **컨슈머 그룹별 lag**(kafka-exporter), DLQ 비율(`reason`별), 종단
  지연 p50/p95/p99, MySQL 배치 크기/쓰기 지연, WebSocket 세션 수, 추적 항공기 수.
- 종단 지연 계산: api가 delta를 송신할 때 `now(벽시계) - emit_wall_ms` 를 히스토그램에 기록한다. 이를 위해 api는 state 레코드 헤더의 `emit_wall_ms`를 보관한다. `emit_wall_ms` 헤더가 없거나 숫자가 아닌 레코드(tombstone 포함)는 측정에서 제외하고 음수는 0으로 기록한다. delta의 upsert만 기록하고 snapshot은 제외한다.
- api 지표 이름: `api_ws_sessions`(WebSocket 세션 수), `api_aircraft_tracked`(추적 항공기 수), `api_e2e_latency_seconds`(종단 지연 히스토그램)(D37).

---

## 12. 테스트 전략

| 층         | 대상                                                     | 방법                                                                                                                                                                         |
|-----------|--------------------------------------------------------|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 단위 | `GeoUtil`, `Units`, 검증 규칙, phase 판정, adsb.fi/adsb.lol 응답과 trace 매핑 | JUnit |
| 구조        | 패키지 의존 방향, 벽시계 금지, 앱 간 의존 금지                           | ArchUnit (CONVENTIONS.md 6장)                                                                                                                                               |
| 토폴로지      | processor 로직 전체                                        | **`TopologyTestDriver`** — 필수 시나리오: ①중복 ②순서 뒤바뀜(허용 범위/초과) ③순간이동 1회 및 연속 3회(기준점 재설정) ④이륙→착륙 이벤트 및 근처 공항 기록 ⑤공항 진입/이탈 히스테리시스 ⑥긴급 squawk 전환 ⑦SIGNAL_LOST 후 tombstone ⑧DLQ 사유별 ⑨값이 없는 신호(편명 미수신·유지·만료·새 값·late 점) |
| 통합        | collector→Kafka→processor→sink→Redis/MySQL             | Testcontainers. 골든 입력을 넣고 결과 행/키 수와 값 검증                                                                                                                                   |
| 멱등        | 같은 입력 2회 처리                                            | Redis 값 불변, MySQL 행 수 불변(UNIQUE 키)                                                                                                                                         |
| E2E(리플레이) | 오염 주입 리플레이 | 서버가 응답에 담은 종류별 주입 건수(`replay_injected_total{kind}`)와, 주입 없는 기준 실행 대비 증가분이 일치하는지 검증: 중복→`processor_duplicates_total`, 늦은 점→`processor_late_total`, glitch→`collector_dropped_total`(범위·icao24)와 `processor_dropped_total`(순간이동). 기대값과 허용 오차는 13장 P3 DoD(D38) |
| 부하        | speed 1→10→100                                       | 처리량, lag, 지연, CPU/메모리 기록(P4)                                                                                                                                               |
| 장애        | 앱/브로커 강제 종료                                            | lag 회복 시간, 중복/유실 여부                                                                                                                                                        |

골든 데이터셋은 `testdata/`에 작은 jsonl(수백 줄)로 두고, 기대 결과도 함께 커밋한다.

---

## 13. 단계별 작업과 완료 기준 (DoD)

공통 DoD: `./gradlew build` 통과, 새 코드에 단위 테스트.

### P0. 기반 (약 1주, 둘 다)

- Gradle 멀티모듈, 버전 카탈로그, Spotless, CI(빌드+테스트)
- `common`: record, Json, Units, GeoUtil(+단위 테스트)
- `infra/docker-compose.yml`, 토픽 생성 스크립트, MySQL init SQL(`infra/mysql/init/01_schema.sql`)
- CI(GitHub Actions)와 ArchUnit 뼈대, PR/이슈 템플릿, CODEOWNERS (CONVENTIONS.md)
- **DoD**: `docker compose --env-file ../.env up -d` 후 `create-topics.sh` 실행, Kafka UI에서 5개 토픽 확인, 콘솔로 `aircraft.raw`에 테스트 메시지 1건이 들어가고 읽힘.

### P1. MVP 한 줄 연결 (약 1~2주)

- collector(adsb.fi 어댑터) → raw 발행. processor **최소 버전**: 검증 + 통과 → clean/state 발행(중복·이벤트 로직은 P3), tombstone과 ctx 정리(`ctx.retention-ms`) 주기 작업
- sink-redis(Lua 업서트), api(REST 1·2·7, WebSocket), 프론트(`scope1090-fe`)
- **DoD**: 브라우저(`http://localhost:8080`)에서 한국 상공 항공기가 표시되고
  갱신된다. `curl "localhost:8080/api/v1/aircraft?min_lat=33&min_lon=124&max_lat=39&max_lon=132"` 가 `count>0`.

### P2. 이력과 리플레이 (약 1~2주)

- 리플레이용 가짜 소스 서버와 데이터 준비 스크립트(별도 저장소, Python): adsb.lol 릴리스 → 한국 박스 필터 → JSONL → adsb.fi 형식 응답. collector는 `collector.source` 설정과 `source=replay`일 때 `ts_ingest_ms`를 응답의 `now`로 정하는 작은 변경
- sink-mysql(`track_points`, PartitionManager), api의 REST 3(항적, 24h 상한)·4(검색)
- **DoD**: 항공기 클릭 시 과거 항적 표시. 리플레이로 같은 화면 재현. 같은 입력 2회 투입해도 `track_points` 행 수 불변. 파티션 자동 추가/삭제 동작 확인.

### P3. 스트림 처리 본 구현 (약 2~3주)

- processor 전체 구현(9.3.3~9.3.8): 중복/순서/순간이동/플래그/phase/이벤트(이륙·착륙 포함)/`SIGNAL_LOST` 주기 작업. 12장 `TopologyTestDriver` 시나리오 전부 통과
- sink-mysql-events(`flight_events`), api의 REST 5·6, 이벤트/DLQ 확인용 Grafana 패널
- **DoD**: 오염 주입 리플레이(dup 2%, late 1%, glitch 0.1%)에서 주입 없는 기준 실행 대비 증가분이 종류별 주입 건수와 허용 오차 내 일치(중복→`processor_duplicates_total`, 늦은 점→`processor_late_total`, glitch→`collector_dropped_total`/`processor_dropped_total`).
  기준 실행은 주입 없이 같은 입력·시드·시작 시각으로 2회 이상 돌린다. 기대값은 늦은 점·glitch는 종류별 주입 건수, 중복은 `주입 건수 × (1 − 2 × 기준 중복률)`(기준 중복률 = 기준 실행의 `processor_duplicates_total / processor_records_in_total` 평균)이고, 허용 오차는 `max(기준 실행 간 차이, 기대값의 10%)`이다(D38).
  공항별 이륙/착륙 이벤트가 `/airports/{icao}/traffic`에 나온다.
- `common`의 `AirportIndex`(+단위 테스트), `tools/fetch-static.sh`(OurAirports `airports.csv`): 이벤트 규칙(이륙/착륙, 공항 진입/이탈)에서 사용

### P4. 규모와 안정성 (약 2주, 둘 다)

- 리플레이 speed 1→10→100 측정(처리량, lag, p95 종단 지연, CPU/메모리). 최대 속도 측정을 위한 Kafka 직접 발행 도구를 둘지는 P4 시작 때 정한다.
- 장애 훈련(processor/sink/브로커 재시작), `exactly_once_v2` 실험, WebSocket 부하 테스트(동시 세션 수천, 다양한 bbox)
- 병목 개선(파티션/스레드/배치 크기/직렬화) 반영 후 재측정
- **MySQL 병목 기록**: INSERT 지연, 컨슈머 lag, 이력 조회 지연 측정 결과를 `docs/benchmarks.md`에 남긴다.
- **DoD**: 결과 문서 `docs/benchmarks.md`에 **수치 3개 이상**("초당 X건 처리", "p95 종단 지연 Y초", "장애 후 Z초 내 lag 회복")과 측정 조건 기재.

### P5. AI Agent (아래 14장)

### P6. 회원가입/로그인 (아래 15장)

---

## 14. P5 — AI Agent 명세

**전제**: P1~P4가 안정된 뒤에만 시작한다. LLM은 **해석·조회·설명**만 하고, 위치/판정/계산은 코드가 한다.

### 14.1 구조

- `api` 모듈의 패키지 `org.teamerum.api.agent`에 구현한다(읽기 포트만 사용, 쓰기 포트 의존 금지. 이상 조사 결과 저장 전용 포트는 14.3 참조)(별도 서비스 만들지 않음).
- `LlmClient` 인터페이스(구현: Anthropic Messages API, 도구 호출). 설정 `agent.model`(예: `claude-sonnet-5-5`, 검증 필요), 키는
  환경변수 `ANTHROPIC_API_KEY`.
- Agent 엔드포인트는 **로컬 바인딩(127.0.0.1) + 전역 호출 상한 + 사용자별 일일 한도**로 보호하고, 인증(15장) 적용 후에는 USER 이상만 허용한다. `agent.enabled=false`가 기본이고 명시적으로
  켠다.

### 14.2 도구(Tool) — 모두 **읽기 전용**, 입력 스키마 검증, 시간/행 수 상한 강제

| 도구                     | 입력                                           | 출력(핵심)                                                                       |
|------------------------|----------------------------------------------|------------------------------------------------------------------------------|
| `get_aircraft_in_area` | min_lat,max_lat,min_lon,max_lon, min_alt_ft? | 최대 50건 AircraftView + `stream_now_ms`                                        |
| `search_aircraft`      | q                                            | 최대 20건                                                                       |
| `get_aircraft_detail`  | icao24                                       | 상태+기체정보+`age_sec`,`quality`                                                  |
| `get_track_summary`    | icao24, from_ms, to_ms                       | **요약 통계만**: 거리(nm), 지속시간, 최대/평균 고도·속도, 선회 횟수, 구간 수, 데이터 공백 구간. 원시 점은 반환하지 않음 |
| `get_airport_traffic`  | icao, window_min                             | 출도착 건수/목록(최대 50)                                                             |
| `get_events`           | type?, icao24?, airport?, from_ms, to_ms     | 최대 50건                                                                       |

- 단위는 필드명에 포함(`altitude_ft`, `speed_kt`). 모든 응답에 `call_id`가 붙고, **데이터 부재는 `status:"no_data"`로 명시**한다.
- 시간 범위는 최대 24시간, 반환 행은 최대 50건으로 서버가 강제한다.

### 14.3 Agent 종류

1. **질의 Agent** `POST /api/v1/agent/query {"question": "..."}` → 도구 호출 루프 → 구조화 응답. **먼저 구현**한다.
2. **이상 조사 Agent**: `agent-investigator` 그룹으로 `aircraft.events`(`EMERGENCY_SQUAWK`, `RAPID_DESCENT`, `SIGNAL_LOST`)를 구독,
   이벤트 1건마다 조사 → 결과를 MySQL `event_analyses`(스키마는 DDL 참조)에 저장(이벤트당 1건, UNIQUE `event_id`). 저장은 sink 계열 어댑터가 아니라 agent 전용
   쓰기 포트로 한다. 항공기별 쿨다운 10분, 전체 호출은 시간당 상한(`agent.investigator.max-per-hour`, 기본 30)으로 제한한다. 상한을 넘은 이벤트는 모델을 호출하지 않고 건너뛰며(`agent_investigations_skipped_total{reason="capped"}`) 쿨다운도 소모하지 않는다. 상한은 프로세스 메모리 기준이라 api를 재시작하면 초기화된다.

### 14.4 응답 스키마 (정확성 장치)

```json
{
  "answer": "KAL123은 현재 고도 12,000ft로 하강 중입니다.",
  "claims": [
    {
      "field": "alt_baro_ft",
      "value": 12000,
      "source_call_id": "call_2"
    }
  ],
  "facts_as_of_stream_ms": 1765595003000,
  "confidence_note": "데이터는 3초 전 기준",
  "tool_calls": [
    "call_1",
    "call_2"
  ]
}
```

- **수치 검증기(Validator)**: `claims`의 각 `(field,value,source_call_id)`를 해당 도구 결과와 대조한다. 불일치/출처 없음이면 응답을 거부하고 1회 재생성, 그래도
  실패하면 "확인 불가"로 응답한다. `answer` 문장 내 숫자도 정규식으로 추출해 `claims`나 도구 결과에 존재하는지 확인한다.
- "현재"라는 표현은 `age_sec`이 60 이하일 때만 허용한다. 그 외에는 "N초/분 전 기준"으로 표기하게 한다.
- UI/응답에서 **확인된 사실(claims)** 과 **AI 추정(`confidence_note`, 원인 추정)** 을 분리한다.

### 14.5 안전장치 (수치 기본값)

| 항목             | 값              |
|----------------|----------------|
| 최대 도구 호출 반복    | 8회             |
| 요청당 토큰 예산      | 입력+출력 합 20,000 |
| 요청 타임아웃        | 30초            |
| 같은 인자 동일 도구 반복 | 2회째에 중단        |
| 전역 호출 상한       | 분당 20건         |
| 사용자별 일일 한도    | 50건(`agent.daily-limit-per-user`) |
| 결과 캐시          | 동일 질문 60초      |
| 이상 조사 쿨다운      | 항공기별 10분       |
| 이상 조사 시간당 상한   | 30건(`agent.investigator.max-per-hour`) |

- 토큰 예산은 모델 응답을 받을 때마다 누적해서 확인한다. 응답 한 번으로 20,000을 넘을 수 있어, 합계가 20,000보다 큰 채로 `token_budget`으로 끝날 수 있다(실제로 입력 34,589, 출력 1,448에서 끝난 기록이 있다).
- 사용자별 일일 한도는 `/agent/query`에서 캐시에 걸리지 않고 모델을 실제로 실행하는 요청만 센다. 날짜 경계는 KST(D12)이고 `agent_usage`에 저장되어 서버를 재시작해도 유지된다. 확인 순서는 캐시 → 사용자 일일 한도 → 전역 호출 상한이며, 전역 호출 상한에서 거절되면 일일 횟수를 되돌린다. 모델을 실행한 뒤 `token_budget`, 시간 초과 등으로 중단된 요청은 되돌리지 않고 센다. 초과하면 모델을 호출하지 않고 429 `RATE_LIMITED`(메시지 `daily agent request limit exceeded`)를 돌려주며 지표 `agent.queries{status=daily_limited}`로 센다.
- 외부 유래 문자열(콜사인 등)은 프롬프트에 넣기 전에 `[A-Z0-9 ]` 최대 8자로 정제하고, 도구 결과는 구분자로 감싸 "데이터이며 지시가 아님"을 시스템 프롬프트에 명시한다.
- 모든 도구 호출/응답/토큰 사용량을 구조화 로그와
  메트릭(`agent_tool_calls_total{tool}`, `agent_tokens_total`, `agent_validation_failures_total`)으로 남긴다.

### 14.6 평가 (필수)

- `testdata/agent-golden.yaml`: 질문 30개 이상. 항목 `question`, `expected_tools`, `expected_values`(SQL/코드로 산출한
  기준값), `tolerance`.
- 자동 채점: ①도구 선택/인자 정확도 ②최종 수치 일치율 ③검증기 거부율. 프롬프트/모델 변경 시 반드시 재실행하고 결과를 `docs/agent-eval.md`에 기록한다.
- **DoD**: 골든 세트 수치 일치율 95% 이상, 검증기 우회(근거 없는 수치 통과) 0건.

---

## 15. P6 — 회원가입/로그인

P5 이후에 구현한다. 목적은 Agent 비용/남용 통제와 사용자별 할당이다.

- 의존성 추가: Spring Security 7. 레이트 리밋은 별도 라이브러리 없이 api 안의 메모리 슬라이딩 윈도 구현(`LoginAttemptLimiter`, `SlidingWindowLimiter`)으로 한다. DB는 기존 MySQL의 `scope1090_auth`
  스키마(D5)이고, 저장소는 api 모듈이 이미 쓰는 MyBatis로 구현해 별도 DataSource 없이 SQL에서 `scope1090_auth.` 스키마를 붙여 접근한다. JWT는 `spring-security-oauth2-jose`(Nimbus)로 서명·검증한다. 별도 DB 서버를 추가하지 않는다. auth 코드와 관심 항공기(`org.teamerum.api.watch`) 코드는 레이어드(controller→service→repository, D9, D40).
- 테이블 `users`, `refresh_tokens`, `agent_usage`, `watch_items` — 정의는 `infra/mysql/init/01_schema.sql`(시각은 BIGINT epoch ms, 재사용
  탐지용 `family_id`). 사용자별 Agent 일일 한도의 "하루" 경계는 **KST**(D12).
- 비밀번호: BCrypt(strength 12) 또는 Argon2. 정책: 최소 10자, 최대 72바이트(BCrypt 한계). 이메일은 앞뒤 공백을 제거하고 소문자로 저장한다.
- 토큰: **액세스 JWT 15분**(HS256, 서명 비밀키는 환경변수 `JWT_SECRET`, 32바이트 이상. 없거나 짧으면 api가 기동하지 않는다), **리프레시 토큰 7일**(DB에는 **해시만** 저장, 사용 시 **회전**, 로그아웃/재사용 감지 시 폐기).

| 엔드포인트                       | 설명                                                             |
|-----------------------------|----------------------------------------------------------------|
| `POST /api/v1/auth/signup`  | `{email,password,display_name}` → 201                          |
| `POST /api/v1/auth/login`   | `{email,password}` → `{access_token,refresh_token,expires_in}` |
| `POST /api/v1/auth/refresh` | `{refresh_token}` → `{access_token,refresh_token,expires_in}`(회전) |
| `POST /api/v1/auth/logout`  | `{refresh_token}` → 204. 토큰이 속한 로그인 세션(가족) 전체 폐기 |
| `GET /api/v1/me`            | 내 정보                                                           |
| `PATCH /api/v1/me`          | `{display_name}` → 200, `GET /api/v1/me`와 같은 사용자 객체          |
| `DELETE /api/v1/me`         | `{password}` → 204. 사용자 계정 삭제                              |
| `POST /api/v1/watch-items`            | `{icao24, memo}` → 201 + 항목. 내 관심 항공기 추가                        |
| `GET /api/v1/watch-items`             | 전체 회원의 항목 목록 `{count, items}`. `mine=true`, `limit`, `offset` |
| `GET /api/v1/watch-items/{id}`        | 항목 상세                                                       |
| `PATCH /api/v1/watch-items/{id}`      | `{memo}` → 200 + 항목. 본인 것만                                  |
| `DELETE /api/v1/watch-items/{id}`     | 204. 본인 것만                                                    |

- 오류 응답은 9.5.2와 같은 형식이다. 이미 가입된 이메일은 409 `EMAIL_ALREADY_EXISTS`, 로그인 실패는 401 `INVALID_CREDENTIALS`, 토큰이 없거나 변조·만료됐거나 사용자가 삭제된 `/me` 요청은 401 `UNAUTHORIZED`다.
- 리프레시 토큰이 없거나 만료·폐기·재사용된 경우는 모두 같은 401 `INVALID_REFRESH_TOKEN`이다. 이미 사용된 토큰을 다시 보내거나 같은 토큰으로 동시에 갱신해 선점에 실패하면 같은 가족의 모든 토큰을 폐기한다. 로그아웃해도 이미 발급된 액세스 토큰은 만료(최대 15분)까지 유효하다.
- 로그인 실패 메시지는 **계정 존재 여부를 구분하지 않는다**(`INVALID_CREDENTIALS`).
- 로그인 시도는 요청의 접속 IP(`getRemoteAddr()`, `X-Forwarded-For`는 신뢰하지 않음)와 정규화한 이메일(앞뒤 공백 제거, 소문자) 조합마다 분당 5회(`auth.login-limit-per-minute`)로 제한한다. 성공과 실패를 구분하지 않고 시도 전체를 세며, 한도를 넘으면 비밀번호를 확인하지 않고 429 `RATE_LIMITED`(메시지 `too many login attempts`)를 돌려준다. 상태는 메모리에만 있어 재시작하면 초기화되고 인스턴스 간에 공유하지 않는다. 키는 최대 10,000개이며, 가득 차면 1분 이상 지난 키를 정리하고 그래도 가득 차 있으면 새 키의 시도는 거절한다.
- `PATCH /api/v1/me`는 `display_name`만 수정한다. 앞뒤 공백을 제거하고 1~50자를 검증하며(가입과 같은 규칙) 잘못되면 400 `INVALID_PARAMETER`(`details.param=display_name`)다. 이메일과 역할은 수정할 수 없고 요청에 있어도 반영하지 않는다.
- `DELETE /api/v1/me`는 `{password}`를 로그인과 같은 방식으로 확인하고 `users` 행을 삭제해 204를 돌려준다. `refresh_tokens`, `agent_usage`는 `ON DELETE CASCADE`로 함께 지워지며 복구할 수 없다. 비밀번호가 틀리거나 없으면 401 `INVALID_CREDENTIALS`다. 비밀번호를 확인하기 전에 로그인과 같은 시도 제한(접속 IP와 인증된 사용자의 이메일 조합, 로그인과 같은 한도를 공유)으로 센다. 한도를 넘으면 비밀번호를 확인하지 않고 429 `RATE_LIMITED`다.
- 탈퇴한 뒤 같은 이메일로 다시 가입할 수 있다. 이전 리프레시 토큰은 401 `INVALID_REFRESH_TOKEN`, 이전 액세스 토큰으로 `/me`를 부르면 401 `UNAUTHORIZED`다. 액세스 토큰 검증은 DB를 보지 않으므로 `/me` 외 경로에서는 만료(최대 15분)까지 통과한다.
- 관심 항공기 항목은 `id`, `icao24`, `memo`, `created_ms`, `updated_ms`, `author {id, display_name}`, `mine`(요청자의 항목이면 true)으로 응답한다. 목록과 상세는 전체 회원의 항목을 보여주되 `memo`는 작성자 본인의 응답에만 담고 다른 회원에게는 키를 뺀다. 목록은 `updated_ms` 내림차순, `limit`은 기본 50·최대 100, `offset`은 기본 0이며 `mine=true`면 내 항목만 돌려준다.
- `POST`의 `icao24`는 필수이며 `Icao24.of`로 정규화·검증하고(형식 오류는 400 `INVALID_PARAMETER`) 실제 존재 여부는 검증하지 않는다. `memo`는 선택이고 앞뒤 공백을 제거하며 최대 500자다. `icao24`는 수정할 수 없고 `PATCH`는 `memo`만 받는다.
- 같은 항공기를 이미 담았으면 409 `ALREADY_WATCHED`, 한 회원이 100개를 넘게 담으면 409 `WATCH_LIMIT_EXCEEDED`, 없는 항목은 404 `NOT_FOUND`, 남의 항목의 수정·삭제는 403 `FORBIDDEN`이다. `limit`·`offset` 범위 오류는 400 `INVALID_PARAMETER`(`details.param`)다. 탈퇴한 사용자의 액세스 토큰으로 쓰기 요청을 하면 401 `UNAUTHORIZED`다. 회원이 탈퇴하면 항목도 함께 삭제된다(D40).
- 접근 정책(역할은 액세스 토큰의 `role` 클레임, 역할을 바꾸면 다음 토큰 갱신부터 적용):

  | 경로 | 익명 | USER | ADMIN |
  |------|------|------|-------|
  | `/api/v1/auth/**`, `/actuator/**`, `/v3/api-docs/**`, `/swagger-ui/**`, `/error`, `/ws/aircraft` | 허용 | 허용 | 허용 |
  | `/api/v1/aircraft/**`, `/api/v1/airports/**`, `/api/v1/events` | 허용(`auth.map-public=true`, 기본) | 허용 | 허용 |
  | `/api/v1/agent/**`, `/api/v1/me`, `/api/v1/watch-items/**` | 401 | 허용 | 허용 |
  | `/api/v1/status` | 401 | 403 | 허용 |
  | 그 밖의 경로 | 401 | 403 | 403 |

  `auth.map-public=false`면 지도 REST는 USER 이상만 허용하고 익명은 401이다. WebSocket 핸드셰이크는 이 설정과 무관하게 항상 열려 있다(WebSocket에는 인증이 없다. 아래 항목). 토큰이 없거나 잘못되면 401 `UNAUTHORIZED`, 역할이 부족하면 403 `FORBIDDEN`이다. 정의되지 않은 경로는 404 대신 401 또는 403이다. ADMIN 계정은 가입 API로 만들지 않고 DB의 `users.role`을 직접 `ADMIN`으로 갱신한다. 사용자별 Agent 일일 할당량은 기본 50회이고(`agent.daily-limit-per-user`), 14.5의 규칙으로 센다.
- WebSocket(`/ws/aircraft`)은 인증 없이 열려 있고 공개 지도 데이터 구독만 제공한다. 클라이언트 메시지는 `subscribe`, `unsubscribe`, `ping`이다. WebSocket 인증은 두지 않았다.
- 보안 기본: HTTPS는 배포 시 프록시에서 종단, 비밀값 로그 출력 금지. 허용 오리진을 정하는 CORS 설정은 아직 없다(Spring Security 기본값).
- 테스트: 가입/로그인/갱신/로그아웃/수정/탈퇴/관심 항공기 통합 테스트, 토큰 만료·변조·재사용, 레이트 리밋, 권한별 접근.

---

## 16. 비기능 요구 (초기 목표, 측정으로 갱신)

- 로컬 단일 머신에서 P1 기준 5,000 msg/s 이상 처리, P4 목표는 측정 후 `docs/benchmarks.md`에 확정.
- 종단 지연 p95: 라이브(5초 폴링 기준 소스 지연 제외) 3초 이내.
- 앱 재시작 후 상태 복구: processor는 changelog로, api는 state 토픽 재소비로 복구(준비 상태 전까지 서비스 거부).
- 모든 싱크는 멱등. 같은 입력을 두 번 처리해도 결과가 같아야 한다.

---

## 17. 외부 서비스 확인 사항과 주의

1. adsb.fi v3: 초당 1회, 반경 250nm, 개인·비상업, 출처 표기와 링크 필수. 한도 초과 시 응답 형식은 문서에 없으므로 429/백오프 처리를 구현 시 실제 응답으로 확인
2. adsb.lol: 한도가 문서마다 다르다(공식 하루 500회, README는 제한 없음) — 429와 `Retry-After` 처리 필수
3. adsb.lol 과거 기록: 사용할 연도의 `globe_history_<연도>` 저장소와 릴리스 파일 이름·크기 확인(연도별 저장소는 연말에 아카이브될 수 있음), trace 점 형식은 readsb 문서(`README-json.md`) 기준
4. OurAirports `airports.csv` 최신 URL과 컬럼 — 확인
5. 지도 타일 제공처: 개발에는 데모 스타일, 운영에는 무료 티어 또는 자체 호스팅(PMTiles)
6. 한국 영역 외로 수집 범위를 넓히면 호출 수와 데이터량이 급증하므로 bbox 설정으로 통제한다. 반경 250nm 제한 때문에 원 두 개로 bbox를 덮고 bbox 밖은 폐기한다(9.2.1).
7. 이벤트·검증 임계값은 모두 설정 키이며 기본값은 9.3.9에 있다.
8. OpenSky(예약): 인증 방식, 크레딧 계산, 응답 헤더 이름은 어댑터를 만들 때 공식 문서로 다시 확인한다(9.2.5).

## 18. 용어집

| 용어          | 뜻                                                      |
|-------------|--------------------------------------------------------|
| ADS-B       | 항공기가 위치/속도를 방송하는 감시 방식                                 |
| icao24      | 항공기 고유 24비트 주소(16진수 6자리)                               |
| squawk      | 관제 응답기 4자리 코드(7500 납치, 7600 통신두절, 7700 비상)             |
| stream time | Kafka Streams가 처리한 레코드 타임스탬프의 최대값(여기서는 `ts_ingest_ms`) |
| compact 토픽  | 키별 최신 값만 유지하는 토픽(tombstone=null은 삭제 의미)                |
| DLQ         | 처리 실패 메시지를 보관하는 토픽                                     |
| tombstone   | 값이 null인 레코드(키 삭제 신호)                                  |
| 히스테리시스      | 진입/이탈 임계값을 다르게 두어 경계 떨림을 막는 방식                         |
