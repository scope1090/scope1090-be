# scope1090 결정 기록

형식: 번호, 날짜, 결정, 이유, 영향 범위. 확정된 결정만 적는다. 바뀐 결정은 지우지 않고 새 번호로 추가한다.
이 문서의 변경은 사람이 확인하고 승인한다(D16).

## D1. 비행 구간(flight) 모델은 두지 않는다 (2026-12-13)
- **결정**: 항공기 상태와 이력은 `icao24` 기준으로 다룬다. 비행 구간 식별자와 출발/도착 공항 추정은 범위에 넣지 않는다. 이륙/착륙은 이벤트(`TAKEOFF`, `LANDING`)로만 기록한다.
- **이유**: ADS-B에는 출발/도착지 정보가 없고 이륙·착륙 위치로 추정하면 수신 단절 시 틀릴 수 있다. 확인 가능한 사실만 제공한다.
- **영향**: 항적 조회의 구간 분리는 시간 공백 기준, 공항 현황은 "구역 내 현재 항공기"를 제공.

## D2. 앱 4개를 별도 프로세스로 실행한다 (2026-12-13)
- **결정**: collector, processor, sink, api를 독립 Spring Boot 앱으로 실행한다. 앱끼리 직접 호출하지 않고 Kafka와 저장소로만 연결한다. Kafka, Redis, MySQL은 Docker로 따로 띄운다.
- **이유**: 앱 하나를 종료하고 복구 시간을 측정하는 장애 실험이 가능하고, 병목 앱만 독립 확장할 수 있다. 2인이 운영할 수 있도록 앱 수를 4개로 제한한다.
- **트레이드오프**: 운영 대상이 늘어난다. 개발 중에는 인프라만 `docker compose up`, 앱은 `./gradlew :모듈명:bootRun`으로 실행한다.

## D3. Gradle 멀티모듈(common + 앱 4개)을 사용한다 (2026-12-13)
- **결정**: 저장소 1개에 모듈 5개. 앱 모듈은 `common`만 의존하고 앱끼리 의존하지 않는다. `common`에는 메시지 형식, 단위 변환, 지리 계산처럼 공유가 필요한 것만 둔다.
- **이유**: 모듈별로 책임이 분리되고 의존성이이 분리되며(Streams는 processor만), 앱 간 직접 참조를 빌드가 막는다.
- **검토한 대안**: 단일 모듈 + 프로파일(경계가 약함), 저장소 4개(공통 형식 배포 부담).

## D4. Kafka 클라이언트: collector·sink·api는 Spring Kafka, processor는 Kafka Streams (2026-12-13)
- **결정**: collector, sink, api는 `spring-kafka`(`KafkaTemplate`, `@KafkaListener`), processor는 `kafka-streams`(Spring은 설정과 시작/종료만 담당).
- **이유**: Spring Boot 방식으로 Kafka를 다룰 수 있고, 상태 있는 처리는 Kafka Streams의 상태 저장소와 장애 복구를 활용한다.
- **검토한 대안**: `kafka-clients` 직접 사용(코드량 증가), Spring Cloud Stream(추상화 수준이 높음).

## D5. 로그인용 DB는 MySQL (2026-12-13)
- **결정**: 사용자, 리프레시 토큰, AI 사용량은 MySQL(`scope1090_auth`)에 저장한다.
- **이유**: PostgreSQL 전용 기능을 쓰지 않고(공항 근접 검색은 메모리 인덱스), 이력 저장소와 같은 서버를 쓸 수 있으며 JPA/Spring Data로 바로 사용할 수 있다.

## D6. 항적 이력과 이벤트는 MySQL에 저장하고 포트 뒤에 둔다 (2026-12-13)
- **결정**: `track_points`, `flight_events`를 MySQL에 저장한다. 저장소는 Kafka, Redis, MySQL 3종이다. 이력 저장·조회는 `TrackPointWriter/Reader`, `EventWriter/Reader` 포트 뒤에 두어 sink·api가 구현체를 모르게 한다.
- **이유**: 한국 영역 라이브 규모(하루 약 100만 건, 추정)는 MySQL로 충분하다. 구성요소를 늘리지 않아 운영 부담이 작다.
- **설계**: 일 단위 `RANGE` 파티션(오래된 데이터는 파티션 DROP), PK `(icao24, ts_event_ms)`, JDBC 배치 INSERT(`rewriteBatchedStatements=true`), 중복은 `INSERT IGNORE`. 조회는 시간 범위가 필수인 소수 패턴으로 제한한다.
- **측정**: P4에서 INSERT 지연, 컨슈머 lag, 조회 지연을 측정해 `docs/benchmarks.md`에 기록한다.

## D7. 원본 보관은 Kafka `raw` 토픽(3일)만 사용한다 (2026-12-13)
- **결정**: 별도 객체 저장소 없이 Kafka `raw`의 3일 보관을 원본 보관으로 한다.
- **이유**: 구성요소를 최소화한다. 재처리는 3일 이내 원본에 대해 가능하다.
- **감수하는 것**: 3일보다 오래된 원본은 재처리할 수 없고, MySQL이 이력의 유일한 원천이다. 필요하면 덤프로 백업한다.

## D8. 이름과 패키지 (2026-12-13)
- **결정**: Gradle `rootProject.name = "scope1090"`, 그룹 `org.teamerum`, 앱 패키지 `org.teamerum.<모듈>`, Java + Spring Boot. 저장소는 `scope1090/scope1090-be`.
- **영향**: 문서·패키지·MySQL 스키마·Redis 키 접두어 등 이름이 쓰이는 모든 곳.

## D9. 앱 내부 구조: 포트-어댑터 라이트, 로그인만 레이어드, DDD 풀세트는 쓰지 않는다 (2026-12-13)
- **결정**: 핵심 규칙(검증, phase, 이벤트 판정)은 프레임워크 없는 순수 Java(`domain`)로 두고 Kafka·Redis·MySQL·HTTP는 어댑터로 분리한다. 포트는 저장소와 소스 어댑터처럼 교체·테스트 대체가 필요한 곳에만 만든다. 로그인은 Controller-Service-Repository 레이어드.
- **이유**: 규칙을 Kafka 없이 단위 테스트할 수 있고, 저장소 교체(D6)와 라이브·리플레이 동일 코드가 가능하다. 데이터 파이프라인이라 DDD 풀세트(애그리거트 등)는 클래스만 늘린다.
- **규칙**: `domain`은 Spring·Kafka·JDBC를 import하지 않고 `common.model` 외에는 의존하지 않는다. 어댑터가 도메인을 호출하며 반대는 없다. ArchUnit으로 강제한다.
- **패키지**: `org.teamerum.common`, `collector`(source, kafka), `processor`(domain, topology, config), `sink`(port, adapter/in/kafka, adapter/out/mysql·redis), `api`(port, adapter/in/rest·ws·kafka, adapter/out/mysql·redis, live, auth)

## D10. 개발 규칙·협업 방식 (2026-12-13)
- **결정**: GitHub Flow(main 보호, 이슈별 짧은 브랜치, merge commit PR, develop 없음), Conventional Commits, 계약(`common/model`, 토픽, API) 변경은 `contract` 라벨 + 선합의 + 2인 확인. ArchUnit·Spotless·gitleaks·Testcontainers를 CI 체크로 둔다. 상세는 `CONVENTIONS.md`.
- **이유**: 2인 팀에는 단순한 흐름이 맞고, 구조 규칙은 테스트로 강제해야 어겨도 바로 드러난다.

## D11. DB 스키마 (2026-12-13)
- **결정**: 모든 시각은 BIGINT epoch ms(UTC). `track_points` PK `(icao24, ts_event_ms)` + 일 단위 RANGE 파티션 + `pmax` 안전 파티션. `flight_events`는 파티션 없이 PK `event_id`. DB는 `scope1090_data`, `scope1090_auth` 2개.
- **이유**: JDBC 시간대 변환 오류를 막고 Kafka의 `*_ms`와 일치시킨다. 파티션 테이블은 FK와 파티션 컬럼 없는 UNIQUE를 쓸 수 없다. 파티션 생성이 누락돼도 INSERT가 실패하지 않도록 `pmax`를 둔다.
- **영향**: sink(MySQL 어댑터, PartitionManager), api(읽기). 상세는 `schema/DB-GUIDE.md`.

## D12. AI 사용량 일 경계는 KST (2026-12-13)
- **결정**: `agent_usage.usage_day`는 KST(Asia/Seoul) 기준 날짜. 앱에서 `Clock`(zone=Asia/Seoul)로 계산해 저장한다. 나머지 시각은 epoch ms(UTC).
- **이유**: 사용자가 한국에 있어 "하루" 체감과 일치한다.

## D13. 수집 범위는 한국 항공영역 (2026-12-13)
- **결정**: 실시간 수집은 bbox(33,124,39,132)로 한정한다.
- **이유**: 데이터량과 API 호출 크레딧을 통제한다.
- **한계**: 해외 출발/도착 정보는 다루지 않는다.

## D14. 항적 조회 상한과 이벤트 종류 (2026-12-13)
- **결정**: 항적 조회(R3) 최대 24시간(`api.track.max-range-hours=24`, 초과 시 400 `INVALID_PARAMETER`). 이벤트 enum 7종: `TAKEOFF`, `LANDING`, `AIRPORT_ENTER`, `AIRPORT_EXIT`, `EMERGENCY_SQUAWK`, `RAPID_DESCENT`, `SIGNAL_LOST`. 이벤트 종류는 소스 API가 아니라 processor 규칙으로 판정한다. 공항은 근처에 있으면 붙이고 없으면 NULL.
- **이유**: 대량 조회로 인한 DB·API 부하를 막는다. enum 이름 변경·삭제는 계약 변경이며 추가만 허용한다.
- **영향**: `common`(EventType), processor 이벤트 규칙, api R3 검증.

## D15. 프로젝트 골격 (2026-12-13)
- **결정**: Gradle **Groovy DSL** 멀티모듈(common/collector/processor/sink/api), 소스는 전부 Java 21, Spring Boot 4.2.0, 버전은 `gradle/libs.versions.toml`. 초기 의존성에서 Security(P6), JPA(JDBC 사용), Lombok(record 사용)은 제외하고 필요 시점에 추가한다.
- **이유**: Spring Initializr 기본값과 같고 팀에 익숙하다. Security 스타터는 모든 엔드포인트를 잠가 초기 동작 확인을 방해한다.

## D16. 문서는 저장소 `docs/`에서 관리하고 변경은 사람이 승인한다 (2026-12-13)
- **결정**: `SPEC.md`, `decisions.md`, `CONVENTIONS.md`, `schema/`를 `docs/`에 둔다. `docs/` 변경은 CODEOWNERS 승인을 받는다. AI 코딩 도구는 사람의 명시적 지시 없이 `docs/`를 수정하지 않는다(`AGENTS.md`). 문서 변경은 가능하면 `docs:` 커밋 또는 별도 PR로 분리한다.
- **이유**: 코드와 설계 문서의 버전을 함께 추적하되, 문서 내용이 의도 없이 바뀌는 것을 막는다.
- **영향**: PR 템플릿의 문서 갱신 항목, 스키마 변경 시 DDL(`infra/mysql/init/01_schema.sql`)과 `docs/schema/`를 같은 PR에서 수정.

## D17. 데이터 소스 (2026-12-13)
- **결정**: 실시간 주 소스는 adsb.fi v3, 예비는 adsb.lol(응답 형태가 같아 같은 파서). 리플레이는 adsb.lol 과거 기록(`globe_history`, ODbL 1.0). OpenSky는 예약으로 두고 `SourceAdapter` 포트만 준비하며 어댑터는 만들지 않는다. airplanes.live(API 키 필요), ADS-B Exchange(월 1회 샘플만), FlightAware(유료)는 사용하지 않는다. SPEC의 이전 기술(OpenSky 기본 라이브, ADS-B Exchange 리플레이)을 대체한다.
- **이유**: 키 없이 무료로 호출할 수 있고 한국 상공 한 번에 약 100대를 받는다. 실제 호출로 응답 구조를 확인했다. 리플레이 데이터는 한국 구간 하루 약 102만 점이라 부하 시험에 충분하다. OpenSky는 OAuth, 단위 변환, 크레딧 관리가 필요해 한 줄 연결(P1)에는 과하다.
- **영향**: collector(`AdsbAdapter`, `ReplayRunner`), `AircraftReport.source` 값(`adsb_fi`, `adsb_lol`, `replay`), SPEC 9.2, 10, 13, 17장, 프론트 출처 표기(adsb.fi 링크 필수).

## D18. 수집 중복·충돌·범위 규칙 (2026-12-13)
- **결정**: (1) `ts_event_ms = now − round(seen_pos×1000)`. (2) 같은 `(icao24, ts_event_ms)`는 중복이며, 값이 달라도 **먼저 온 값을 유지**하고 `processor_key_conflicts_total`로 센다. (3) 같은 좌표라도 `ts_event_ms`가 다르면 새 점으로 저장한다. (4) `alt_baro == "ground"`이면 `alt_baro_ft`를 생략하고 `on_ground=true`. (5) 실시간 수집은 반경 250nm 원 두 개(중심 (36.0,125.0), (36.0,130.0))로 bbox(D13)를 덮고 bbox 밖은 collector에서 폐기한다. (6) `AircraftReport`에 선택 필드 `sig_type`을 추가한다. (7) 원 두 개에 같은 `hex`가 모두 있으면 `ts_event_ms`가 큰 점을 쓴다(먼저 온 값 규칙은 서로 다른 라운드와 소스 사이의 같은 `(icao24, ts_event_ms)`에만 적용).
- **이유**: 같은 점을 다시 받으면 같은 값이 나오고 새 점이면 앞으로 이동함을 두 소스에서 확인했다. 과거 기록에서 같은 키 충돌이 0.37%이고 그중 94%가 `adsb_icao_nt`라 가장 단순한 규칙(먼저 온 값)을 택한다. 원 하나로는 bbox 모서리가 250nm를 넘어 덮이지 않는다(대전 중심 226~304nm). 2026-12-13 실측(adsb.fi 원 2개): 박스 안 92대 중 두 원 공통 68대, 원 1만 23대, 원 0만 1대. 공통 68대 중 61대는 `ts_event`가 달랐다(최대 7.8초). 라운드 사이 같은 `ts_event` 반복은 약 8%(11/138), `seen_pos`는 중앙값 0.3초·상위 1% 52초·최대 60초.
- **영향**: collector(파서, 범위), processor(중복·충돌 처리), `common`(`AircraftReport.sigType`), `track_points`에 `sig_type` 컬럼 추가(#20에서 결정, DDL은 #22, `schema/`는 같은 이슈의 docs PR).

## D19. 편명·등록번호는 processor가 유지하고 sink-redis는 상태를 교체한다 (2026-12-14)
- **결정**: (1) 입력에 `callsign`이 없으면 processor가 직전 값으로 채운다. 마지막으로 실제 받은 `ts_event_ms`에서 `processor.ctx.callsign-carry-ms`(기본 600000)가 지나면 채우지 않는다. (2) `registration`은 시간 제한 없이 직전 값으로 채운다. (3) 채운 값은 `clean(late=false)`, `state`, `events`에 적용한다. (4) late 점은 채우지 않으며, late·DLQ·중복 레코드는 저장 값을 바꾸지 않는다. (5) tombstone을 발행할 때 저장 값을 비운다. (6) 다른 선택 필드는 채우지 않는다. (7) sink-redis는 더 새로운 상태를 받으면 `ac:{icao24}`를 지우고 다시 쓴다.
- **이유**: `HSET`만으로는 이번 상태에 없는 고도·속도 등 옛 값이 남는다. 편명은 신호에 따라 빠질 수 있어 유지하되, 이전 편명이 계속 남지 않도록 시간을 제한한다. 유지 로직을 processor 한 곳에 두면 Redis와 api가 같은 값을 갖는다.
- **알려진 한계**: `track_points`에서는 실제 수신값과 채운 값을 구분할 수 없다. 기본 10분은 실측 근거가 없어 조정할 수 있다. 리플레이 입력은 준비 단계(SPEC 9.2.3)에서 `callsign`을 이어받으므로 10분 제한이 적용되지 않는다.
- **영향**: processor(`TrackContext`, 처리 알고리즘, 주기 작업, 설정), sink-redis(Lua), sink-mysql(채운 값이 `track_points`에 저장), api(표시하는 값). `common/model` 필드, `flags`, DB 스키마 변경은 없다.

## D20. 리플레이는 collector 밖의 가짜 소스 서버로 한다 (2026-12-14)
- **결정**: (1) 리플레이는 별도 저장소(Python)의 가짜 소스 서버가 adsb.fi 응답 형식으로 돌려주고, collector는 `collector.adsb.base-url`만 바꿔 호출한다. (2) `collector.source`(`adsb_fi`/`adsb_lol`/`replay`)를 추가하고, `source=replay`이면 `ts_ingest_ms`를 응답의 `now`에서 가져온다. (3) `ts_event_ms`는 보정하지 않고, 배속은 서버가 `now`를 진행시키는 크기로 정한다. (4) 평소는 실제 데이터, 부하는 합성 데이터를 섞는다. (5) 오염 주입은 서버가 하고 응답에 담은 건수만 센다. 검증은 주입 없는 기준 실행 대비 증가분으로 한다. (6) 새 저장소는 조직에 두고 SPEC 9.2.3의 변환 규칙(편명 이어받기 포함)을 옮긴다. (7) 최대 속도 측정용 Kafka 직접 발행 도구는 P4에서 정한다.
- **이유**: 리플레이가 collector의 실제 경로(어댑터, 파서, 병합, 429·타임아웃 처리)까지 통과해야 전체 파이프라인을 검증한다. `ts_ingest_ms`를 응답의 `now`로 두면 배속을 쓰면서도 `ts_event_ms ≤ ts_ingest_ms`가 유지되고 SPEC 8.1과 일치한다. 서버가 지연, 429, 5xx를 낼 수 있어 소스 장애도 재현한다.
- **영향**: collector(`collector.source`, 수집 시각 규칙), docs(SPEC 3·6.1·8·9.2·10·12·13장, CONVENTIONS §2), 새 저장소. `common/model` 변경 없음.

## D21. tombstone 주기 작업은 P1에 넣는다 (2026-12-14)
- **결정**: (1) tombstone 발행과 ctx 정리(`ctx.retention-ms`) 주기 작업을 P1에 넣고, `SIGNAL_LOST`와 나머지 이벤트는 P3에 둔다. (2) tombstone은 `tombstoneEmitted`로 한 번만 발행하고, 새 점이 반영되면 `signalLostEmitted`와 함께 해제한다. (3) tombstone 헤더는 `schema_version`만 붙이고, api는 종단 지연 측정에서 제외한다.
- **이유**: 주기 작업이 없으면 사라진 항공기가 P3 전까지 Redis와 `aircraft.state`에 남는다. ctx 정리가 없으면 `track-ctx`가 줄지 않는다. 입력 레코드가 없는 tombstone에 벽시계로 `emit_wall_ms`를 채우면 SPEC 8.2에 어긋난다.
- **영향**: processor(`TrackContext`, 처리 알고리즘, 주기 작업), sink-redis(tombstone 처리를 P1부터 확인), api(헤더 없는 레코드 처리). `common/model` 필드 변경 없음.

## D22. on_ground는 조건을 만족할 때만 추정하고 phase는 값이 없으면 UNKNOWN으로 한다 (2026-12-14)
- **결정**: (1) 입력에 `on_ground`가 없을 때, 고도와 속도가 둘 다 있고 `alt_baro_ft <= 100`, `gs_kt < 40`이면 true로 추정하고 `ON_GROUND_INFERRED`를 붙인다. 그 외에는 추정하지 않고 비워 둔다(false로 단정하지 않는다). (2) 범위 밖이라 제거된 고도·속도로는 추정하지 않는다(고도 → 속도 → `on_ground` 순서). (3) phase는 `on_ground`가 비어 있으면 지상으로 보지 않고, 수직속도가 없으면 `UNKNOWN`이다. 수직속도가 ±500 안인데 고도가 없어도 `UNKNOWN`이고, 수직속도가 ±500을 벗어나면 고도가 없어도 `CLIMB`/`DESCENT`이다. (4) 보정 플래그는 enum 선언 순서로 순회되게 한다.
- **이유**: 고도나 속도가 없는데 false로 단정하면 `on_ground` true→false 전환으로 판정하는 TAKEOFF·LANDING(P3)이 오탐할 수 있다. 값이 없는 것과 지상이 아닌 것을 구분해 둔다. 플래그 순서가 실행마다 달라지면 같은 입력의 JSON과 `track_points.flags` 문자열이 달라져 재처리 비교가 어렵다.
- **영향**: processor(`CorrectionRule`, `PhaseClassifier`), docs(SPEC 9.3.3의 5, 9.3.5). `common/model` 필드 변경 없음. 이륙·착륙 판정(P3)은 `on_ground`가 비어 있는 경우를 전환으로 보지 않도록 구현한다.

## D23. sink-redis는 처리할 수 없는 메시지를 DLQ로 보내고, Redis 쓰기 실패는 성공할 때까지 재시도한다 (2026-12-14)
- **결정**: (1) 해석할 수 없는 값, 값이 `null` 문자열이거나 `icao24`가 없는 값, key가 없는 레코드, key와 `icao24`가 다른 레코드는 Redis에 저장하지 않고 `aircraft.dlq`에 `DlqEnvelope`로 보낸다. 사유는 해석 문제는 `PARSE_ERROR`, key 문제는 `INVALID_ICAO24`이고 `detail`로 구분한다. `failed_at_stream_ms`는 Kafka 레코드 timestamp다. 로그와 `sink_records_skipped_total{sink,reason}`을 남긴다. (2) Redis 저장, DLQ 발행 완료, ack 순서로 처리한다. Redis 쓰기나 DLQ 발행이 실패하면 횟수 제한 없이 backoff를 두고 재시도하며 성공하기 전에는 오프셋을 커밋하지 않는다. (3) `|lon| > 180`이면 `geo:aircraft`에 넣지 않는다.
- **이유**: 해석할 수 없는 메시지는 다시 읽어도 결과가 같아 재시도하면 뒤 메시지가 막힌다. CONVENTIONS §3대로 원인과 원본을 DLQ에 남겨 대량 실패도 추적할 수 있게 한다. Redis를 먼저 써야 Redis 장애 중 재시도 때 DLQ가 중복 발행되지 않는다. Redis 메모리 부족처럼 풀리면 성공하는 상태도 명령 오류로 오므로 예외 종류만으로 영구 오류를 가르지 않는다. 범위 밖 경도는 `GEOADD`가 거부해, 같은 배치에 그 항공기의 tombstone이 있으면 재시도가 끝나지 않는다.
- **알려진 한계**: DLQ 발행이 일부만 성공한 뒤 재시도하면 같은 메시지가 DLQ에 중복될 수 있다. DLQ 발행이 계속 실패하면 저장도 멈춘다. 계속 실패하는 쓰기가 있으면 그 컨슈머의 저장이 모두 멈추며 자동 알람은 없다. 범위 밖 경도는 `ac:{icao24}`에 그대로 저장된다.
- **영향**: sink(리스너, 오류 처리, `DlqWriter`, `RedisStateWriter`, 메트릭), docs(SPEC 6.4, 7.1, 9.4.1, 9.4.4). `common/model`, DLQ 값 형식·key·파티션, API 변경 없음. `aircraft.dlq` 생성 앱에 sink-redis가 추가된다.

## D24. MySQL 접근은 MyBatis로 하고 중복은 ON DUPLICATE KEY UPDATE로 처리한다 (2026-12-15)
- **결정**: (1) `track_points` 저장은 MyBatis를 쓰고 SQL은 매퍼 XML에 둔다. (2) 중복은 D6의 `INSERT IGNORE` 대신 `ON DUPLICATE KEY UPDATE`(처음 값 유지)로 처리한다. (3) DB url, username, password는 커밋하지 않는 `application-local.yml`의 `sink.mysql.*`에 둔다.
- **이유**: MyBatis는 팀 기술 스택이다. `INSERT IGNORE`는 중복이 아닌 오류도 경고로 낮춰, 잘못된 행이 드러나지 않고 저장되거나 버려질 수 있다.
- **검토한 대안**: `JdbcTemplate`.
- **알려진 한계**: `mybatis-spring-boot-starter` 4.1.0의 공식 지원 범위는 Spring Boot 4.1이며, 4.2.0에서는 통합 테스트 통과로만 확인했다. 앱 전용 DB 계정은 아직 없다.
- **영향**: sink(MySQL 어댑터, 설정), docs(SPEC 2, 9.4.2, 10장). `common/model`, 토픽, API, DB 스키마 변경 없음.

## D25. api는 읽을 수 없는 상태 메시지를 DLQ로 보내지 않고 로그만 남긴다 (2026-12-15)
- **결정**: api가 `aircraft.state`에서 반영할 수 없는 레코드(해석할 수 없는 값, 값이 `null` 문자열, key가 없는 레코드, key와 `icao24`가 다른 레코드)를 만나면 사유, partition, offset, key를 로그로 남기고 건너뛴다. `aircraft.dlq`에는 보내지 않는다. CONVENTIONS §3의 DLQ 규칙에 대한 api의 예외다.
- **이유**: api는 인스턴스마다 다른 그룹으로 시작할 때마다 `aircraft.state`를 처음부터 읽어, DLQ로 보내면 같은 레코드가 재시작과 인스턴스 수만큼 중복으로 쌓인다. 같은 토픽을 읽는 sink-redis가 해석할 수 없는 메시지를 DLQ에 남긴다(D23).
- **알려진 한계**: 건너뛴 메시지는 api 로그에만 남는다. sink-redis가 실행되지 않으면 DLQ에 남지 않는다.
- **영향**: api(상태 리스너), docs(SPEC 9.5.1). `common/model`, 토픽, API 변경 없음.

## D26. GET /api/v1/status의 응답 필드와 준비 전 응답 (2026-12-15)
- **결정**: (1) 응답 필드는 `ready`, `stream_now_ms`, `count`, `last_state_elapsed_ms`다. (2) 상태 복원 전에도 200으로 응답하고 `ready`는 `false`다. (3) 값이 아직 없는 `stream_now_ms`, `last_state_elapsed_ms`는 생략한다.
- **이유**: `/status`는 파이프라인 상태를 확인하는 용도라 준비 전에도 상태를 볼 수 있어야 한다. null 필드 생략은 메시지 형식(SPEC 5장 JSON 규칙)과 같다.
- **영향**: api(status 응답), 프론트(`scope1090-fe`), docs(SPEC 9.5.2). `common/model`, 토픽 변경 없음.

## D27. 항공기 조회 REST 1·2의 응답과 오류 규칙 (2026-12-16)
- **결정**:
  (1) `GET /api/v1/aircraft/{icao24}`는 감싸지 않은 `AircraftView` 1건을 반환한다.
  (2) `GET /api/v1/aircraft`는 `GEOSEARCH`에 `COUNT`를 두지 않고, bbox와 고도로 재필터한 뒤 bbox 중심에서 가까운 순으로 `limit`건을 반환한다. `truncated`는 조건에 맞는 건수가 `limit`을 넘으면 `true`이고, `count`는 응답에 담은 건수다.
  (3) `min_alt_ft`는 `alt_baro_ft`와 비교한다. 값을 지정하면(0 포함) `alt_baro_ft`가 없는 항공기는 지상 항공기를 포함해 제외한다. WebSocket 구독의 `min_alt_ft`에도 같은 규칙을 적용한다.
  (4) 상태 복원 전이거나 `stream_now_ms`가 아직 없으면 두 API는 503 `NOT_READY`로 응답한다. `/status`(D26)와 `/actuator`는 대상이 아니다.
  (5) Redis 조회에 실패하면 503 `UPSTREAM_UNAVAILABLE`로 응답한다.
  (6) 필수 좌표 누락, 숫자가 아닌 값, 범위를 벗어난 좌표, 1 미만이거나 5000을 넘는 `limit`, `^[0-9a-f]{6}$`에 맞지 않는 `icao24`는 400 `INVALID_PARAMETER`다. `min_lat > max_lat`는 400 `INVALID_BBOX`다. `min_lon > max_lon`은 날짜변경선을 넘는 bbox로 처리한다.
  (7) `age_sec`은 초 단위 정수로 소수는 버리고, 음수면 0으로 한다.
- **이유**: `COUNT`는 재필터 전에 결과를 자른다. 중심 근처 저고도 3대와 먼 곳 고고도 1대에 `COUNT 3`, `min_alt_ft=10000`으로 조회하면 조건에 맞는 1대가 있어도 0대가 나온다(Redis 7.4.12에서 확인). `age_sec`, `stale`은 `stream_now_ms`로 계산하므로 이 값이 없으면 응답을 만들 수 없다. sink가 Redis를 쓰는 시점이 api가 상태를 소비하는 시점보다 빠를 수 있어 `age_sec`이 음수가 될 수 있다.
- **알려진 한계**: 영역 안 후보를 모두 읽으므로 넓은 bbox는 조회량이 커진다. `aircraft.state`가 비어 있으면 readiness가 UP이어도 두 API는 503이다. 잘릴 때 남기는 기준이 REST(중심에서 가까운 순)와 WebSocket(icao24 사전순)에서 다르다.
- **영향**: api(REST 1·2, WebSocket의 `min_alt_ft`), 프론트(`scope1090-fe` 목 서버와 일부 다름), docs(SPEC 9.5.2). `common/model`, 토픽 변경 없음.

## D28. WebSocket 구독의 상한 처리와 오류 규칙 (2026-12-16)
- **결정**:
  (1) `max_results`는 `snapshot` 이후의 `delta`에도 적용한다. 세션이 보고 있는 항공기 수가 `max_results`이면 새 항공기를 추가하지 않고, 이미 보고 있는 항공기의 갱신과 제거는 계속 보낸다. 자리가 나면 조건에 맞는 항공기가 다음에 갱신될 때 추가한다.
  (2) 상태 복원 전이거나 `stream_now_ms`가 아직 없으면 `subscribe`에 `NOT_READY`로 응답한다.
  (3) bbox 누락, 숫자가 아닌 좌표, 범위를 벗어난 좌표, `min_lat > max_lat`는 `INVALID_BBOX`다. `min_lon > max_lon`은 날짜변경선을 넘는 bbox로 처리한다.
  (4) 1 미만이거나 3000을 넘는 `max_results`, 정수가 아닌 `min_alt_ft`, 해석할 수 없는 메시지, 알 수 없는 `type`은 `INVALID_PARAMETER`다. `max_results` 생략은 2000, `min_alt_ft` 생략 또는 null은 고도 필터 없음이다.
  (5) `error`를 보낼 때 연결과 기존 구독은 유지한다.
  (6) `unsubscribe`에는 응답하지 않는다. `seq`는 재구독하거나 구독을 해제해도 초기화하지 않는다.
- **이유**: `delta`에 상한이 없으면 구독 후 시간이 지나면서 `max_results`를 넘을 수 있다. 매번 사전순 상위를 다시 고르는 방식은 상한 밖 항공기까지 추적해야 하고 보이던 항공기가 교체된다. `age_sec`, `stale`은 `stream_now_ms`로 계산한다(D27과 같음).
- **알려진 한계**: `snapshot` 이후 보이는 집합은 icao24 사전순 상위와 달라질 수 있다. `delta`에는 `truncated`가 없어 `snapshot` 이후에 상한에 도달한 것은 클라이언트가 알 수 없다. bbox의 좌표 오류 코드는 WebSocket(`INVALID_BBOX`)과 REST(`INVALID_PARAMETER`, D27)가 다르다.
- **영향**: api(WebSocket), 프론트(`scope1090-fe` 목 서버와 일부 다름), docs(SPEC 9.5.3). `common/model`, 토픽 변경 없음.

## D29. 영역 조회에서 복원할 수 없는 Redis 상태의 처리 (2026-12-19)
- **결정**: `GET /api/v1/aircraft`는 Redis 상태를 복원할 수 없는 항공기(필수 필드 누락, 잘못된 값, 해시가 아닌 키)를 error 로그를 남기고 목록에서 제외한다. `GEOSEARCH` 후보로 읽은 상태가 하나도 복원되지 않으면 500 `INTERNAL_ERROR`로 응답한다. 이 판정은 재필터 전 후보 기준이다. `min_alt_ft`는 정수만 받는다(D28과 같음).
- **이유**: 1대 때문에 지도 전체가 안 뜨는 것과, sink·api의 상태 형식이 어긋났는데 `count: 0`으로 보이는 것을 둘 다 막기 위해서다. D27에는 이 규칙과 `min_alt_ft`의 타입이 없었다(D27의 보완, PR #73).
- **알려진 한계**: 검색 영역에 여유가 있어 작은 bbox 바로 밖의 깨진 1대만 있어도 500이 나올 수 있다.
- **영향**: api(REST 1), docs(SPEC 9.5.2). `common/model`, 토픽 변경 없음.

## D30. WebSocket 허용 출처와 느린 클라이언트 판정 (2026-12-19)
- **결정**:
  (1) 연결을 허용하는 `Origin`은 `api.ws.allowed-origin-patterns`로 정하며 기본값은 `http://localhost:*`, `http://127.0.0.1:*`다. 그 밖의 출처는 403으로 거부한다. `Origin`이 없는 연결은 허용한다.
  (2) `snapshot`·`delta` 송신이 `api.ws.send-time-limit-ms`(기본 5000) 이상 끝나지 않으면 느린 클라이언트로 보고 세션을 종료하며 `api_ws_slow_closed_total`을 올린다. 송신 버퍼가 `api.ws.buffer-size-limit-bytes`(기본 8MiB)를 넘어도 같다. 판정은 flush 주기(1초)마다 하므로 실제 종료는 5~6초 사이다.
- **이유**: 프론트 개발 서버(Vite) 프록시는 `Origin`을 그대로 전달하고 `Host`만 api 주소로 바꾼다. Spring의 기본 동일 출처 검사로는 403이 나온다. api는 `127.0.0.1`에만 바인딩하므로 로컬 출처만 허용한다.
- **알려진 한계**: 배포 시 다른 출처에서 접속하려면 설정을 바꿔야 한다. 로컬 개발 환경 기준이다.
- **영향**: api(WebSocket), 프론트 개발 서버 설정, docs(SPEC 9.5.3, 10장). `common/model`, 토픽 변경 없음.

## D31. 프론트는 `scope1090-fe`(Vue)를 사용하고 정적 `index.html`은 만들지 않는다 (2026-12-19)
- **결정**: 프론트는 별도 저장소 `scope1090-fe`(Vue 3, Vite, MapLibre GL JS, deck.gl)로 개발한다. api는 정적 페이지를 제공하지 않는다. 개발 중에는 Vite 개발 서버가 `/api`, `/ws`를 api(`SCOPE_API_TARGET`, 기본 `http://127.0.0.1:8080`)로 프록시한다.
- **이유**: 프론트를 별도 저장소로 개발하기로 해 api에 `index.html`을 생성·포함할 필요가 없어졌다(#60에 명시). 화면 요구는 SPEC 9.5.4를 그대로 따른다.
- **영향**: docs(SPEC 2, 3, 9.5.1, 9.5.4, 13장). api 코드 변경 없음.


## D32. 항적 조회(REST 3)의 기본 시각, 빈 결과, 구간 분리 (2026-12-19)
- **결정**:
  (1) `to_ms` 기본값은 벽시계가 아니라 `stream_now_ms`이고, `from_ms` 기본값은 `to_ms`의 6시간 전이다. `to_ms`를 생략했는데 상태 복원 전이면 503 `NOT_READY`다. `to_ms`를 주면 준비 전에도 조회한다.
  (2) 기록이 없는 항공기도 404가 아니라 200으로 응답하고 `original_count`는 0, `segments`는 빈 배열이다.
  (3) `simplified`는 점이 `max_points`를 넘어 실제로 줄였을 때만 `true`다. `simplify=false`이면 `max_points`와 관계없이 전부 돌려준다.
  (4) `from_ms > to_ms`, 음수 시각, 정수가 아닌 값, 2 미만이거나 10000 초과인 `max_points`, `true`/`false`가 아닌 `simplify`, 형식이 틀린 `icao24`는 400 `INVALID_PARAMETER`다. MySQL 조회 실패는 503 `UPSTREAM_UNAVAILABLE`이다.
  (5) 구간은 날짜변경선(경도 차이 180° 초과)에서만 나눈다. 시간 공백 기준으로는 나누지 않는다. D1의 영향 항목("항적 조회의 구간 분리는 시간 공백 기준")과 다르다.
- **이유**: 리플레이 중에는 벽시계 기준의 기본 조회가 비어 버린다. 없는 항공기와 기록이 없는 항공기를 항적 API는 구분할 수 없다. 시간 공백 기준(몇 분인지)은 SPEC 9.5.2(3)에 없다.
- **알려진 한계**: 신호가 끊겼다 이어진 항적은 선으로 이어진다. `simplify=false`는 응답이 커질 수 있다. 앱 전용 읽기 전용 DB 계정이 없어 sink와 같은 계정을 쓴다(D24의 한계 그대로). 프론트 목 서버는 없는 항공기에 404를 주고 `max_points` 1을 허용해 실제 api와 다르다.
- **영향**: api(REST 3), 프론트(`scope1090-fe` 목 서버와 다름), docs(SPEC 9.5.2). `common/model`, 토픽 변경 없음.

## D33. 항공기 검색(REST 4)의 응답과 정렬 (2026-12-19)
- **결정**:
  (1) 응답은 `{"stream_now_ms", "count", "aircraft": [AircraftView...]}`다.
  (2) `q`는 2~8자이고 콜사인·icao24 접두 일치를 대소문자 구분 없이 본다. 공백은 잘라 내지 않는다.
  (3) 접두 일치가 20건을 넘으면 icao24 사전순 앞 20건이다. 콜사인 일치를 우선하지 않는다.
  (4) `q`가 없거나 길이가 맞지 않으면 400 `INVALID_PARAMETER`(`details.param="q"`)이고, 상태 복원 전이면 503 `NOT_READY`다.
- **이유**: SPEC에 응답 예시가 없어 프론트 목 서버의 `aircraft` 배열에 `stream_now_ms`, `count`를 더했다. 프론트는 `aircraft`만 읽는다.
- **알려진 한계**: 20건을 넘는 접두에서 콜사인 일치가 뒤로 밀릴 수 있다. 프론트가 보내기 전에 공백을 잘라야 한다.
- **영향**: api(REST 4), docs(SPEC 9.5.2). `common/model`, 토픽 변경 없음.

## D34. 이벤트 조회(REST 5)의 응답, 기간, 준비 전 처리 (2026-12-19)
- **결정**:
  (1) 응답은 `{"stream_now_ms", "count", "events": [...]}`이고 이벤트는 `ts_event_ms` 최신순(같으면 `event_id` 역순)이다. 값이 없는 필드는 뺀다.
  (2) `type`, `icao24`, `airport`, `from_ms`, `to_ms`(양끝 포함)는 모두 선택이고 AND로 합친다. `limit`은 기본 100, 1~1000이다.
  (3) `from_ms`, `to_ms`를 주지 않으면 기간 제한 없이 최신 `limit`건이다(항적과 달리 기본 시각과 범위 상한이 없다).
  (4) `type`은 `EventType` 값, `icao24`는 `^[0-9a-f]{6}$`, `airport`는 `^[A-Z]{4}$`이어야 한다. 위반, 음수이거나 정수가 아닌 시각, `from_ms > to_ms`, 범위를 벗어난 `limit`은 400 `INVALID_PARAMETER`다. 이벤트가 없으면 200과 빈 `events`다.
  (5) 상태 복원 전에는 503 `NOT_READY`, MySQL 조회 실패는 503 `UPSTREAM_UNAVAILABLE`이다.
- **이유**: 이벤트는 MySQL에 있어 준비 전에도 조회할 수 있지만, 응답에 `stream_now_ms`를 담으므로 다른 REST와 같이 `NOT_READY`로 한다. `airport` 형식은 `flight_events.airport_icao`가 `CHAR(4)`인 것을 따랐다.
- **영향**: api(REST 5), docs(SPEC 9.5.2). `common/model`, 토픽, 스키마 변경 없음.

## D35. 공항 교통 현황(REST 6)의 구성과 집계 (2026-12-19)
- **결정**:
  (1) 응답은 `{"stream_now_ms", "airport": {"icao","name","lat","lon"}, "window_min", "counts", "aircraft", "events"}`다.
  (2) `aircraft`는 공항 중심 반경 `geofence.enter-km`(15) 안의 현재 항공기다. 고도는 보지 않고(9.3.7의 `alt-max-ft`는 적용하지 않는다) 공항에서 가까운 순이며, 같으면 `icao24` 순이다.
  (3) `events`는 해당 공항의 `TAKEOFF`, `LANDING` 중 `stream_now_ms - window_min` 이후인 것이다. 종류마다 최대 1000건을 조회해 최신순으로 합친다.
  (4) `counts`는 `aircraft`(구역 내 항공기 수), `takeoff`, `landing`(조회한 창 안의 건수)이다.
  (5) `window_min`은 기본 60, 1~1440이다. 잘못된 `icao`(`^[A-Z]{4}$`)·`window_min`은 400 `INVALID_PARAMETER`, `AirportIndex`에 없는 공항은 404 `NOT_FOUND`, 상태 복원 전은 503 `NOT_READY`다.
  (6) 공항 목록은 `static.airports-csv`에서 읽는다. 파일이 없거나 읽을 수 없으면 경고 로그만 남기고 기동하며, 이 API만 503 `UPSTREAM_UNAVAILABLE`이다.
- **이유**: SPEC의 "집계 건수"를 구역 내 항공기 수와 이륙·착륙 건수로 해석했다.
- **알려진 한계**: 창 안에 이륙 또는 착륙이 1000건을 넘으면 `counts`가 잘린다. 고도 제한이 없어 공항 위를 지나가는 고고도 항공기도 포함된다.
- **영향**: api(REST 6), docs(SPEC 9.5.2). `common/model`, 토픽 변경 없음.

## D36. PartitionManager의 파티션 추가·삭제 규칙 (2026-12-19)
- **결정**:
  (1) 시작 직후 1회, 이후 매일 00:05 UTC에 실행한다.
  (2) 오늘부터 `sink.mysql.partition.ahead-days`(7)일 뒤까지 `REORGANIZE PARTITION pmax`로 추가하고, `retention-days`(30)일이 지난 `pYYYYMMDD` 형식 파티션만 `DROP PARTITION`한다.
  (3) 파티션이 이미 있으면 건너뛴다. 중간에 빈 날이 있어도 마지막 파티션 다음 날부터 이어서 추가한다.
  (4) 실패하면 `sink_partition_errors_total`을 올리고 로그만 남긴다. `pmax` 때문에 INSERT는 계속 성공한다.
- **이유**: `REORGANIZE ... pmax`는 마지막 경계 뒤에만 쪼갤 수 있다. DDL은 값을 바인딩할 수 없어 `${}`를 쓰며, 값은 코드가 만든 날짜 이름과 숫자뿐이고 삭제 대상은 `pYYYYMMDD` 형식으로 제한한다.
- **알려진 한계**: 오래 중단됐다가 재시작하면 지나간 날짜의 파티션이 만들어졌다가 같은 실행에서 삭제될 수 있다.
- **영향**: sink(`PartitionManager`, `PartitionPlan`, `PartitionMapper`), docs(SPEC 9.4.3, 9.4.4). `common/model`, 토픽, 스키마 변경 없음.

## D37. api 지표 이름과 종단 지연 기록 범위 (2026-12-19)
- **결정**:
  (1) 지표 이름은 `api_ws_sessions`(열린 WebSocket 세션 수, gauge), `api_aircraft_tracked`(`LiveIndex`의 항공기 수, gauge), `api_e2e_latency_seconds`(histogram)다.
  (2) 종단 지연은 delta의 upsert를 송신할 때만 `now(벽시계) - emit_wall_ms`로 기록하고 snapshot은 제외한다.
  (3) `emit_wall_ms` 헤더가 없거나 숫자가 아닌 레코드(tombstone 포함)는 측정에서 제외하고, 음수는 0으로 기록한다.
- **이유**: SPEC 11장에 지표 이름이 없어 구현에서 정했다. snapshot은 쌓인 상태를 한꺼번에 보내므로 파이프라인 지연이 아니다.
- **영향**: api(`StateListener`, `LiveIndex`, WebSocket), infra(Grafana 패널, 반영 완료), docs(SPEC 11장). `common/model`, 토픽 변경 없음.

## D38. 오염 주입 판정 기준과 주입 점의 집계 규칙 (2026-12-20)
- **결정**:
  (1) 기준 실행은 주입 없이 같은 입력·시드·시작 시각으로 2회 이상 돌린다. 판정은 주입 실행과 기준 실행 평균의 증가분으로 한다.
  (2) 기대값은 늦은 점·glitch는 종류별 주입 건수(`replay_injected_total{kind}`)이고, 중복은 `주입 건수 × (1 − 2 × 기준 중복률)`이다. 기준 중복률은 기준 실행의 `processor_duplicates_total / processor_records_in_total` 평균이다.
  (3) 허용 오차는 `max(기준 실행 간 차이, 기대값의 10%)`이다. 중복(A안)은 scope1090-replay#1에서 합의했고, 다른 종류에도 같은 식을 적용한다(재실험에서 4종이 이 범위 안이었다).
  (4) 주입은 관측을 추가하지 않고 현재 점을 대신해 이전 관측을 내보낸다. 한 주기의 선택은 항공기별로 저장해 원 두 개에 같은 값으로 담고, 항공기당 1건으로 센다. 주입한 점에는 `seen_pos` 상한이 적용되지 않는다.
- **이유**: 2026-12-18 데이터 2시간 8배속 실험에서 늦은 점·범위·icao24·순간이동은 주입 건수와 맞았고, 중복만 주입의 약 79%(+776/986)였다. 주입이 관측을 교체하고 기준 중복률이 약 8%라서 생기는 차이이고 processor 결함 징후는 없었다. 보정식의 기대값은 약 830, 관측은 776이다.
- **검토한 대안**: replay가 주입을 교체 대신 추가하게 바꾸기(건수와 증가분이 직관적이나 별도 저장소 코드와 9.2.3 변경 필요), 중복 허용 오차만 약 25%로 넓히기(간단하나 느슨해 회귀를 놓칠 수 있음).
- **알려진 한계**: 보정식은 이번 데이터(기준 중복률 약 8%, 원 1개, 20초 간격)로 확인한 값이라 다른 입력에서는 다시 확인해야 한다. 중복·늦은 점을 이전 주기 관측이 있는 항공기에서 고르는 것은 replay 코드의 현재 동작을 적은 것이다.
- **영향**: docs(SPEC 8.2, 9.2.3, 12장, 13장 P3), scope1090-replay(코드 변경 없음). `common/model`, 토픽 변경 없음.

## D39. 회원 수정·탈퇴 API: 탈퇴는 삭제, 비밀번호 재입력, DELETE 본문 (2026-12-21)
- **결정**:
  (1) `PATCH /api/v1/me`는 `display_name`만 수정한다. 앞뒤 공백을 제거하고 1~50자를 검증하며, 가입과 같은 검증 규칙을 쓴다. 이메일과 역할은 수정할 수 없고 요청에 있어도 반영하지 않는다.
  (2) 탈퇴는 `users` 행을 삭제하는 방식이다. `refresh_tokens`, `agent_usage`는 기존 `ON DELETE CASCADE`로 함께 지워진다. 탈퇴 유예·복구는 범위에 넣지 않는다.
  (3) `DELETE /api/v1/me`는 본문 `{password}`로 비밀번호를 다시 받고, 로그인과 같은 `PasswordEncoder.matches`로 확인한다. 성공하면 204, 비밀번호가 틀리면 401 `INVALID_CREDENTIALS`, 토큰 문제는 401 `UNAUTHORIZED`다.
  (4) `DELETE`에도 로그인 시도 제한(SPEC 15장, `LoginAttemptLimiter`)을 같은 키 규칙으로 적용한다. 키는 접속 IP와 인증된 사용자의 이메일 조합이다.
  (5) 요청 형식은 `DELETE` + 본문으로 한다. 배포 환경에서 프록시가 본문을 버리면 `POST /api/v1/me/withdraw`로 바꾸는 것을 다시 검토한다(API 계약 변경이므로 이슈 댓글로 합의).
- **이유**: 삭제는 스키마 변경 없이 CASCADE로 끝나고, 탈퇴 뒤 같은 이메일로 재가입할 수 있다. 복구는 이번 범위에서 만들지 않으므로 상태 컬럼과 차단 코드를 추가하는 비활성화의 이점이 작다. 비밀번호 재입력이 없으면 액세스 토큰만 가진 쪽이 계정을 영구 삭제할 수 있다.
- **검토한 대안**: 비활성화(복구 가능하나 `users` 상태 컬럼, 로그인·`/me` 차단, 재가입 시 이메일 유니크 충돌 처리가 필요), 비밀번호 재입력 없음(구현은 단순하나 토큰 탈취 시 삭제를 막지 못함), 시도 제한 없이 진행(빠르나 `DELETE`로 비밀번호를 무제한 추측할 수 있음), `POST /api/v1/me/withdraw`(프록시 문제는 피하나 경로가 `/me`와 달라지고 계약이 바뀜).
- **알려진 한계**: 삭제는 되돌릴 수 없다. 액세스 토큰 검증 필터(`JwtAuthenticationFilter`)는 서명과 만료만 확인하고 DB를 보지 않으므로, 탈퇴한 사용자의 액세스 토큰은 `/me` 외 경로에서 만료(최대 15분)까지 통과한다. 프록시가 `DELETE` 본문을 버리는지는 배포 구조에서 아직 확인하지 않았다.
- **영향**: api(`auth` controller·service·repository, `UserMapper.xml`), docs(SPEC 15장 엔드포인트 표, `verify-api.md`). 계약 변경은 API 추가 2건이며(`PATCH`, `DELETE /api/v1/me`) `common/model`, 토픽, 스키마 변경은 없다.

## D40. 도메인 데이터는 관심 항공기와 메모로 하고, 전체 회원의 항목을 조회하되 메모는 작성자만 본다 (2026-12-22)
- **결정**:
  (1) 필수 기능 F1301~F1304의 도메인 데이터는 관심 항공기와 메모(`watch_items`)로 한다. 지도·항적·이벤트 같은 수집 데이터는 대상이 아니다.
  (2) 전체 회원의 항목을 목록과 상세로 조회할 수 있고 작성자 `{id, display_name}`을 함께 준다. `memo`는 작성자 본인의 응답에만 담는다. 수정·삭제는 본인 것만 허용하며, 남의 항목은 403 `FORBIDDEN`, 없는 항목은 404 `NOT_FOUND`다.
  (3) 회원 한 명은 같은 항공기를 한 번만 담을 수 있고(409 `ALREADY_WATCHED`) 최대 100개까지 담을 수 있다(409 `WATCH_LIMIT_EXCEEDED`). `icao24`는 `Icao24.of`로 정규화·검증하고 실제 존재 여부는 검증하지 않는다. `memo`는 선택이며 앞뒤 공백을 제거하고 최대 500자다.
  (4) 목록은 `updated_ms` 내림차순이고 `limit`(기본 50, 최대 100), `offset`(기본 0)으로 나눠서 조회한다. `mine=true`면 내 항목만 조회한다.
  (5) 회원이 탈퇴하면 항목은 `ON DELETE CASCADE`로 함께 삭제된다(F1308의 정책).
  (6) api가 `scope1090_auth.watch_items`에 쓰는 것을 CONVENTIONS 2-8의 예외로 추가한다. `org.teamerum.api.watch` 패키지는 controller·service·repository 레이어드로 두며, D9의 "로그인만 레이어드"를 이 패키지까지 넓힌다.
- **이유**: 요구 F1302는 "전체 데이터 조회"와 "작성자 정보 함께 제공"을, F1303·F1304는 "자신이 작성한" 데이터의 수정·삭제를 정한다. 항목은 전체에게 보이고 개인 메모는 작성자만 보게 하면 요구와 메모의 성격을 둘 다 지키고, 공개 설정 컬럼 없이 스키마가 작다. 탈퇴 시 처리는 기존 `refresh_tokens`, `agent_usage`와 같은 CASCADE로 통일한다.
- **검토한 대안**: 본인 항목만 조회(요구의 "전체 데이터 조회"와 어긋날 위험), 메모까지 전체 공개(개인 메모가 노출됨), 항목별 공개 설정 `is_public`(스키마·API·화면이 늘어남), 다른 대상(이벤트 코멘트, AI 질의 이력, 항공기 제보, 공항 후기)은 구현 범위와 데이터 의존 때문에 택하지 않았다.
- **알려진 한계**: 어떤 회원이 어떤 항공기를 담았는지는 로그인한 모든 회원에게 보인다. 같은 항공기가 여러 회원의 항목으로 목록에 여러 번 나온다. 존재 여부를 검증하지 않아 오타가 난 유효한 hex도 저장된다. 탈퇴한 사용자의 액세스 토큰은 필터가 DB를 보지 않아 만료까지 통과하므로, 쓰기 요청은 서비스에서 사용자 존재를 확인해 401로 처리한다(D39).
- **영향**: api(`watch` 패키지, `SecurityConfig`, MyBatis 매퍼), infra(`01_schema.sql`), docs(SPEC 15장·9.5.2, `schema/`, `verify-api.md`, CONVENTIONS 2-6·2-8). 계약 변경은 API 5건과 오류 코드 2건이며 `common/model`, 토픽 변경은 없다.
