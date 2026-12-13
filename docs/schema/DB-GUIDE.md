# scope1090 DB 가이드 (처음 보는 사람용)

DDL 원본: `scope1090-schema.sql` / 그림: `scope1090-erd.png`
DB는 MySQL 8, 데이터베이스는 2개입니다.

| DB | 용도 | 시기 |
|----|------|------|
| `scope1090_data` | 항적 이력, 이벤트, AI 분석 결과 | P1~P5 |
| `scope1090_auth` | 회원, 로그인 토큰, AI 사용량 | P6 |

> 현재 위치(가장 최신 상태)는 MySQL이 아니라 **Redis**에 있습니다. MySQL은 "과거 기록"을 보관합니다.
> 데이터 흐름: `Kafka(clean) → sink → track_points`, `Kafka(events) → sink → flight_events`

## 0. 먼저 알아둘 약속

| 약속 | 설명 |
|------|------|
| 시각은 전부 `BIGINT` | 1970-01-01 00:00 UTC부터 지난 **밀리초**입니다. 예: `1797206400000` = 2026-12-14 00:00 UTC. 시간대 변환 버그를 막고 Kafka 메시지의 `*_ms`와 값을 그대로 맞추려는 선택입니다. 화면에 보여줄 때만 변환합니다. |
| 컬럼 이름 끝이 단위 | `_ft`=피트, `_kt`=노트(해상 마일/시), `_fpm`=피트/분, `_deg`=도, `_ms`=밀리초 |
| `icao24` | 항공기마다 고유한 6자리 16진수 주소(소문자). 예: `71be1c`. 항공기를 구분하는 키입니다. |
| 콜사인(callsign) | 항공편 호출부호. 예: `KAL123`. 같은 비행기도 편마다 바뀔 수 있어서 키로 쓰지 않습니다. |
| NULL 허용 | 레이더/수신 상황에 따라 값이 안 올 수 있는 컬럼은 NULL을 허용합니다. |

---

## 1. `track_points` — 항적 점 (이력의 본체)

**한 줄 설명:** 항공기가 "언제 어디에 어떤 상태였는지"를 찍은 점 하나가 한 행입니다. 비행기 한 대가 5~10초마다 점을 보내므로 이 프로젝트에서 **가장 많이 쌓이는 테이블**입니다.

**예시 한 행**

| icao24 | ts_event_ms | lat | lon | alt_baro_ft | gs_kt | track_deg | phase | source |
|--------|-------------|-----|-----|-------------|-------|-----------|-------|--------|
| 71be1c | 1797206412000 | 37.4601 | 126.4407 | 12000 | 310.5 | 87.0 | CLIMB | opensky |

해석: 2026-12-14 00:00:12 UTC에 `71be1c` 항공기가 인천 부근(37.46N, 126.44E)에서 고도 12,000ft, 속도 310kt, 동쪽(87°)으로 상승 중이었습니다.

| 컬럼 | 타입 | NULL | 의미 |
|------|------|------|------|
| `icao24` | CHAR(6) | X | 항공기 식별자. **PK의 앞부분** |
| `ts_event_ms` | BIGINT | X | **항공기가 실제로 그 위치에 있던 시각**(관측 시각). **PK의 뒷부분**이고 파티션 기준 |
| `ts_ingest_ms` | BIGINT | X | 우리 시스템이 데이터를 받은 시각. `ingest − event`가 수집 지연입니다 |
| `lat` / `lon` | DOUBLE | X | 위도 / 경도(도). 없으면 점으로 의미가 없어서 필수 |
| `alt_baro_ft` | INT | O | 기압 고도(피트). 비행기가 보고하는 일반적인 "고도" |
| `alt_geom_ft` | INT | O | GPS(기하) 고도(피트). 기압 고도와 약간 다릅니다 |
| `gs_kt` | FLOAT | O | 대지속도(노트). 지면 기준 속도 |
| `track_deg` | FLOAT | O | 진행 방향(0~360도, 북쪽 0, 동쪽 90) |
| `vrate_fpm` | INT | O | 수직 속도(피트/분). 양수=상승, 음수=하강 |
| `on_ground` | TINYINT(1) | O | 1이면 지상(주기/활주 중), 0이면 공중 |
| `squawk` | CHAR(4) | O | 관제용 응답기 코드(4자리). 7700 같은 값은 비상 상태 의미 |
| `callsign` | VARCHAR(8) | O | 호출부호 |
| `phase` | VARCHAR(8) | O | processor가 계산한 비행 단계(예: 지상/상승/순항/하강). 수신 원본에는 없는 **파생 값** |
| `flags` | VARCHAR(64) | O | processor가 붙인 품질 표시(예: 보정/의심 값). 쉼표로 구분한 짧은 문자열 |
| `source` | VARCHAR(16) | X | 데이터 출처(예: opensky, replay). 소스가 바뀌어도 이력에서 구분하려는 용도 |
| `late` | TINYINT(1) | X | 1이면 **순서보다 늦게 도착한 점**. 기본 0 |

**키와 인덱스: `PRIMARY KEY (icao24, ts_event_ms)`**
- 같은 항공기의 같은 관측 시각은 한 번만 저장됩니다. 같은 메시지가 두 번 와도 중복이 생기지 않습니다(멱등).
- 데이터가 이 키 순서로 정렬되어 저장되므로 "항공기 하나의 최근 N시간 항적"이 빠릅니다. 별도 인덱스는 두지 않았습니다.
- 대신 "특정 시각에 영역 안에 있던 모든 비행기" 같은 조회는 느립니다. 그런 질문은 현재는 Redis(GEO)가 맡습니다.

**파티션**
- `ts_event_ms` 기준으로 하루에 한 파티션(`p20261213`처럼 날짜 이름)을 둡니다. 보관 기한(30일)이 지난 데이터는 행을 지우지 않고 파티션을 통째로 `DROP`해서 즉시 정리합니다.
- 모든 날짜 파티션 뒤에 `pmax`(그 이후 전부) 파티션이 있습니다. 새 날짜 파티션을 미리 못 만들어도 INSERT가 실패하지 않게 하는 안전장치입니다.
- 파티션 테이블은 외래키(FK)를 쓸 수 없습니다. 그래서 다른 테이블과는 FK 없이 값으로만 연결합니다.

---

## 2. `flight_events` — 이벤트 (사건 기록)

**한 줄 설명:** processor가 항적을 보고 "의미 있는 일이 일어났다"고 판단한 것을 한 줄씩 남깁니다. 점(track_points)보다 훨씬 적게 쌓입니다.

`type`은 외부 API가 주는 값이 **아닙니다.** processor가 항적을 분석해 **우리가 정의한 규칙**으로 붙이는 값입니다(비상 squawk 감지, 공항 구역 진입/이탈, 급강하 등). 소스(OpenSky 등)가 바뀌어도 type 값은 그대로입니다. 종류 목록은 SPEC의 이벤트 규칙을 따릅니다.

**예시 한 행**

| event_id | type | icao24 | callsign | ts_event_ms | airport_icao | details |
|----------|------|--------|----------|-------------|--------------|---------|
| (이벤트마다 고유한 ID) | SQUAWK_EMERGENCY | 71be1c | KAL123 | 1797206412000 | RKSI | `{"squawk":"7700"}` |

| 컬럼 | 타입 | NULL | 의미 |
|------|------|------|------|
| `event_id` | VARCHAR(48) | X | **PK.** 이벤트 고유 ID. 같은 이벤트가 중복 전달돼도 한 번만 저장하는 기준. 규칙 + 항공기 + 시각 등으로 만들어 항상 같은 값이 나오게 합니다 |
| `type` | VARCHAR(24) | X | 이벤트 종류 |
| `icao24` | CHAR(6) | X | 어느 항공기에서 발생했는지 |
| `callsign` | VARCHAR(8) | O | 발생 당시 호출부호(참고용 복사본) |
| `ts_event_ms` | BIGINT | X | 이벤트가 발생한 시각 |
| `lat` / `lon` | DOUBLE | O | 발생 위치 |
| `airport_icao` | CHAR(4) | O | 관련 공항의 ICAO 코드(예: `RKSI`=인천). 공항과 무관한 이벤트는 NULL |
| `details` | JSON | O | 이벤트 종류마다 다른 부가 정보. 종류별로 컬럼을 늘리지 않으려고 JSON으로 둠 |

**인덱스**(조회 패턴에 대응)
| 인덱스 | 쓰이는 질문 |
|--------|-------------|
| `ix_ev_ts (ts_event_ms)` | 최근 이벤트 목록 |
| `ix_ev_type_ts (type, ts_event_ms)` | 특정 종류의 최근 이벤트 |
| `ix_ev_airport_ts (airport_icao, ts_event_ms)` | 특정 공항 관련 이벤트 |
| `ix_ev_icao_ts (icao24, ts_event_ms)` | 특정 항공기의 이벤트 |

**왜 파티션이 없나:** 양이 적고, 파티션 테이블은 FK를 못 쓰기 때문입니다. 이 테이블은 `event_analyses`가 FK로 참조합니다.

---

## 3. `event_analyses` — AI 분석 결과 (P5)

**한 줄 설명:** AI Agent가 이벤트 하나를 조사해서 쓴 해설과 그 근거입니다. 이벤트 하나당 최대 한 건입니다(1:0..1).

| 컬럼 | 타입 | NULL | 의미 |
|------|------|------|------|
| `id` | BIGINT AUTO_INCREMENT | X | PK. 자동 증가 번호 |
| `event_id` | VARCHAR(48) | X | 어떤 이벤트에 대한 분석인지. `flight_events.event_id`를 가리키는 **FK**, **UNIQUE**(이벤트당 1건). 이벤트가 삭제되면 같이 삭제(`ON DELETE CASCADE`) |
| `summary` | TEXT | X | 사람이 읽는 요약문 |
| `claims` | JSON | X | 요약 안의 **수치 주장 목록**. 각 항목에 값과 "어느 도구 호출 결과에서 나왔는지(`source_call_id`)"를 담아, 수치가 실제 데이터와 맞는지 검증하는 근거로 씁니다 |
| `model` | VARCHAR(64) | X | 사용한 LLM 모델 이름 |
| `tokens_in` / `tokens_out` | INT | O | 입력/출력 토큰 수(비용 관리용) |
| `status` | VARCHAR(12) | X | `OK`(검증 통과), `REJECTED`(수치 검증 실패로 폐기), `ERROR`(호출 실패) |
| `created_ms` | BIGINT | X | 생성 시각 |

---

## 4. `users` — 회원 (P6)

| 컬럼 | 타입 | NULL | 의미 |
|------|------|------|------|
| `id` | BIGINT AUTO_INCREMENT | X | PK |
| `email` | VARCHAR(254) | X | 로그인 ID. **UNIQUE**. 소문자로 정규화해서 저장(대소문자만 다른 중복 가입 방지) |
| `password_hash` | VARCHAR(255) | X | 비밀번호의 **해시**(예: bcrypt/argon2). 비밀번호 원문은 저장하지 않습니다 |
| `display_name` | VARCHAR(50) | X | 화면에 보일 이름 |
| `role` | VARCHAR(10) | X | `USER` 또는 `ADMIN`. 기본 `USER` |
| `created_ms` | BIGINT | X | 가입 시각 |

## 5. `refresh_tokens` — 로그인 유지 토큰 (P6)

**설명:** 짧게 쓰는 access token이 만료되면, refresh token으로 새로 발급받습니다. 토큰 원문은 저장하지 않고 해시만 저장하므로 DB가 유출돼도 토큰을 바로 쓸 수 없습니다.

| 컬럼 | 타입 | NULL | 의미 |
|------|------|------|------|
| `id` | BIGINT AUTO_INCREMENT | X | PK |
| `user_id` | BIGINT | X | 소유자. `users.id` FK, 회원 삭제 시 함께 삭제 |
| `token_hash` | CHAR(64) | X | 토큰의 SHA-256 해시(16진수 64자). **UNIQUE**, 검색 키 |
| `family_id` | CHAR(36) | X | 같은 로그인 세션에서 재발급된 토큰들의 묶음 ID(UUID). **이미 사용한 토큰이 다시 오면 탈취로 보고** 같은 family 전체를 폐기하는 데 씁니다 |
| `created_ms` | BIGINT | X | 발급 시각 |
| `expires_ms` | BIGINT | X | 만료 시각 |
| `used_ms` | BIGINT | O | 재발급에 사용된 시각. NULL이면 아직 미사용 |
| `revoked_ms` | BIGINT | O | 폐기 시각(로그아웃, 탈취 의심). NULL이면 유효 |

인덱스: `token_hash`(UNIQUE), `user_id`, `family_id`

## 6. `agent_usage` — AI 일일 사용량 (P6)

**설명:** 사용자마다 하루에 AI Agent를 몇 번 호출했는지 셉니다(비용/남용 방지).

| 컬럼 | 타입 | NULL | 의미 |
|------|------|------|------|
| `user_id` | BIGINT | X | 사용자. `users.id` FK. **복합 PK의 앞부분** |
| `usage_day` | DATE | X | 사용 일자. **복합 PK의 뒷부분** (사용자당 하루 한 행) |
| `call_count` | INT | X | 그날 호출 횟수. 기본 0 |

> `usage_day`만 `DATE`를 씁니다. "하루 단위로 센다"는 의미 자체가 날짜이기 때문입니다. 하루의 경계는 **KST(Asia/Seoul) 기준으로 확정(D12)**입니다. 앱에서 KST 날짜를 계산해 저장합니다(다른 시각 컬럼은 계속 UTC epoch ms).

---

## 7. 테이블 사이의 관계

| 관계 | 종류 | 설명 |
|------|------|------|
| `flight_events` 1 — 0..1 `event_analyses` | FK(실제) | 이벤트 하나에 분석 하나(없을 수도 있음) |
| `users` 1 — N `refresh_tokens` | FK(실제) | 한 사용자가 여러 토큰 보유 |
| `users` 1 — N `agent_usage` | FK(실제) | 사용자별 일자별 카운트 |
| `track_points` — `flight_events` | **논리적**(FK 없음) | `icao24`와 시각으로 이어서 조회. 파티션 테이블이라 FK 불가 |

## 8. 자주 하는 질문
- **왜 현재 위치를 MySQL에서 안 읽나요?** 지도는 모든 항공기의 "지금 값"을 초당 여러 번 읽습니다. 그래서 읽기에 빠른 Redis에 최신 상태만 두고, MySQL은 이력 조회용으로만 씁니다.
- **같은 점을 두 번 INSERT하면요?** PK가 같으므로 `ON DUPLICATE KEY UPDATE icao24=icao24`(아무것도 바꾸지 않음)로 무시됩니다.
- **오래된 데이터는요?** 30일이 지난 날짜 파티션을 `DROP PARTITION`으로 삭제합니다.
