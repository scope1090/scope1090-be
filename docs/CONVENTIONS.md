# scope1090 개발 규칙 (CONVENTIONS)

> 대상: 2인 팀 + 코드를 대신 써 주는 AI.
> 원칙: **말로만 있는 규칙은 지켜지지 않습니다. 가능한 규칙은 테스트/CI로 강제합니다.**
> 각 규칙은 `규칙 / 이유 / 강제 방법` 순서입니다. 강제 방법이 "리뷰"뿐인 규칙은 사람이 지켜야 합니다.

---

## 1. 설계 원칙 (왜 이렇게 하는가)

| # | 규칙 | 이유 | 강제 방법 |
|---|------|------|-----------|
| 1 | **계약 먼저**: 코드 전에 `common`의 record(메시지 형식)와 토픽/키/파티션을 확정한다. 앱 4개는 이것으로만 통신한다. | 앱이 Kafka로만 연결되므로 메시지 형식이 곧 API다. 형식이 흔들리면 4개 앱이 같이 깨진다. | Gradle 의존성(앱→`common`만 허용), `contract` 라벨 PR(§5) |
| 2 | **한 줄 먼저 끝까지**: P1에서 수집→Kafka→처리→저장→지도 표시를 가장 단순하게 끝까지 연결하고, 단계마다 깊이를 더한다. | 정교한 로직(검증·이벤트)을 먼저 만들면 연결 문제를 늦게 발견한다. | 단계별 완료 기준(§7) |
| 3 | **앱 단독 검증**: 각 앱은 다른 앱 없이 확인 가능해야 한다. (sink: 콘솔 프로듀서로 `state`에 샘플 투입 / collector: 콘솔 컨슈머로 `raw` 확인) | 한 명이 막혀도 다른 사람이 진행할 수 있다. 장애 원인 분리도 쉽다. | 앱마다 `docs/verify-<app>.md`에 확인 명령어 기록, PR 체크리스트 |
| 4 | **시간은 주입**: `System.currentTimeMillis()`, `Instant.now()`를 직접 쓰지 않고 `Clock`을 주입한다. **processor는 벽시계를 아예 쓰지 않고** 스트림 시간(`ts_ingest_ms`, `ts_event_ms`)만 쓴다. | 라이브와 리플레이가 같은 코드로 돌아야 하고, 시간이 들어가는 로직을 테스트할 수 있어야 한다. | ArchUnit 규칙(§6-2) |
| 5 | **멱등하게**: 같은 메시지를 두 번 처리해도 결과가 같아야 한다. Redis는 "더 새로운 `ts_event_ms`일 때만" 덮어쓰기(Lua), MySQL은 `PRIMARY KEY (icao24, ts_event_ms)` + `INSERT … ON DUPLICATE KEY UPDATE icao24=icao24`. | Kafka는 at-least-once(커밋 전에 죽으면 재처리)이므로 중복은 반드시 생긴다. | 싱크마다 "같은 입력 2회" 테스트(§4) |
| 6 | **단위는 이름에**: `alt_baro_ft`, `gs_kt`, `vrate_fpm`, `track_deg`, `ts_event_ms`. 시간은 epoch **밀리초 UTC** `long`. | 단위 혼동(ft/m, kt/km/h)은 조용히 틀린 값을 만든다. | 리뷰 + (선택) 필드명 패턴 ArchUnit |
| 7 | **icao24는 소문자 hex 6자**로 정규화한다. 파싱하는 곳(collector adapter)에서 한 번만 정규화한다. | 대소문자 차이로 같은 비행기가 둘로 쪼개지는 것을 막는다. Kafka 키/DB PK/Redis 키가 모두 이 값이다. | `common`의 `Icao24` 값 생성자에서 검증 + 단위 테스트 |
| 8 | **출처 필드 분리**: 소스(adsb.fi 등)에 의존하는 코드는 `collector/source/*Adapter`에만 둔다. 그 뒤로는 `AircraftReport`만 흐른다. | 데이터 소스/형식이 바뀌어도 변경 범위를 collector로 한정한다. | 패키지 의존 규칙(§6-2) |
| 9 | **LLM은 hot path에 넣지 않는다**(P5 Agent 포함). 읽기 전용 도구만, 수치는 도구 결과로 검증. | 정확성이 요구되고, 지연/비용/비결정성이 파이프라인을 흔들면 안 된다. | Agent 모듈은 별도 consumer group, 쓰기 포트 접근 불가(ArchUnit). 단, 이상 조사 결과 저장 전용 포트 하나만 예외 |
| 10 | **비밀값은 코드/저장소에 두지 않는다.** `.env`(gitignore) + `.env.example`(키 이름만) | 키 유출 방지 | `.gitignore`, CI의 secret scan
(gitleaks) |

---
## 2. 아키텍처 규칙 (포트-어댑터 라이트, D9)

```
adapter(Kafka, REST, WS, MySQL, Redis)  ──▶  port(인터페이스) / domain(순수 규칙)
                                              domain  ──▶  common.model 외에는 아무것도 의존하지 않음
```

1. **`domain` 패키지는 Spring / Kafka / JDBC / Jackson 등 프레임워크를 import하지 않는다.** 순수 Java라서 빠르게 단위 테스트할 수 있다.
2. **어댑터 → 도메인/포트 방향만 허용.** 도메인이 어댑터를 호출하지 않는다.
3. **포트(인터페이스)는 "바꿀 수 있어야 하거나 테스트에서 가짜로 바꿔야 하는 것"에만 둔다.** (저장소, 소스 어댑터) 나머지에 인터페이스를 남발하지 않는다(YAGNI).
4. **앱끼리 코드를 import하지 않는다.** `collector`, `processor`, `sink`, `api`는 `common`만 의존한다.
5. **`common`에는 Spring 빈이 없다.** record, 순수 유틸(`GeoUtil`, `Units`, `AirportIndex`)만 둔다.
6. **인증(P6)과 관심 항공기(`api.watch`, D40)만 레이어드**(controller → service → repository). DDD(애그리거트 등)는 쓰지 않는다.
7. **Kafka 리스너/Streams 토폴로지는 얇게.** 리스너는 "역직렬화 → 도메인/포트 호출 → ack"만 한다. 규칙 로직을 리스너 안에 쓰지 않는다.
8. **쓰기 경로와 읽기 경로 분리**: `sink`만 DB/Redis에 쓰고, `api`는 읽기만 한다(예외: P6 `scope1090_auth`의 `users`, `agent_usage`, `watch_items`).

### 이름 규칙
- 앱 클래스: `CollectorApplication`, `ProcessorApplication`, `SinkApplication`, `ApiApplication`
- 포트: `~Writer`, `~Reader`(인터페이스). 구현은 기술 이름 접두어: `MysqlTrackPointWriter`, `RedisStateWriter`
- 도메인 규칙: `~Rule`, `~Validator`, `~Classifier`
- Kafka 입력 어댑터: `~Listener`
- 소스 어댑터: `~Adapter`(`AdsbAdapter`)
- 테스트: `클래스명Test`(단위), `클래스명IT`(Testcontainers 통합)

### 디자인 패턴 사용 가이드 (필요한 곳에만)
| 패턴 | 어디에 | 비고 |
|------|--------|------|
| Ports & Adapters | 저장소/소스 | 위 규칙 |
| Strategy | `SourceAdapter` 구현체 교체(라이브 소스) | 설정으로 선택. 리플레이는 collector 밖의 가짜 소스 서버가 맡고 어댑터는 그대로 쓴다(D20) |
| Pipeline / Chain | processor의 검증→분류→이벤트 규칙 단계 | 각 단계는 순수 함수 지향 |
| Value Object (record) | `Icao24`, `Bbox`, 메시지 record | 불변, 생성 시 검증 |
| Factory | 설정으로 어댑터/저장소 선택 | Spring `@Bean`으로 충분, 자체 팩토리 불필요 |
| Observer | 쓰지 않음 | Kafka가 그 역할 |

> 패턴은 목적이 아니라 도구입니다. 위 표에 없는 패턴을 쓰고 싶으면 PR 설명에 이유를 적습니다.

---

## 3. 코드 스타일과 기본 규칙

- Java 21, Spring Boot 4.x, Gradle. 버전은 `gradle/libs.versions.toml` 한 곳에서 관리.
- 포맷: **Spotless**(google-java-format) 자동 정렬. 포맷 논쟁은 하지 않는다.
- 정적 분석: Checkstyle(최소 규칙) 또는 ErrorProne. 경고를 쌓지 않는다.
- 로깅: SLF4J. `System.out`, `e.printStackTrace()` 금지. 로그에 개인정보/토큰 금지.
- 예외: 삼키지 않는다. 처리할 수 없는 메시지는 **DLQ(`aircraft.dlq`)로 보내고** 원인과 원본을 `DlqEnvelope`에 담는다. 재시도 가능한 오류(DB 일시 장애)와 영구 오류(잘못된 형식)를 구분한다.
- null: 도메인 record에서 선택값은 `Optional`을 필드로 쓰지 말고 nullable + 문서화(또는 명시적 `OptionalInt` 등). 팀에서 하나로 정해 `decisions.md`에 기록.
- 설정: `application.yml` + 환경변수 오버라이드. 하드코딩 URL/포트/토픽명 금지(토픽명은 `common`의 상수 한 곳).
- 의존성 추가: 새 라이브러리는 PR 설명에 "왜 필요한지/대안"을 한 줄 적는다.
- DB: 모든 시각은 `BIGINT` epoch ms(UTC). 스키마 변경은 `infra/mysql/init/*.sql`에 파일로 남기고 PR에 포함한다. (마이그레이션 도구는 사용하지 않고 init SQL로 관리한다.)
- API: 응답 JSON 필드는 `snake_case`(Kafka 메시지와 동일), 에러는 일관된 에러 본문 하나로 통일.

---

## 4. 기능 하나를 끝낼 때(완료 정의, Definition of Done)

1. **규칙은 테스트 먼저**: `processor/domain`은 순수 Java이므로 단위 테스트를 먼저 쓴다.
2. **앱 단독 확인**: 다른 앱 없이 콘솔 컨슈머 / `redis-cli` / `curl` / MySQL 쿼리로 확인하고, 확인한 명령어를 `docs/verify-<app>.md`에 남긴다.
3. **멱등 테스트**: 같은 입력을 두 번 넣어 결과가 같은지 확인(싱크마다 필수).
4. **순서 뒤바뀜/중복/늦은 데이터** 케이스 최소 1개(processor/sink).
5. **계약 영향 확인**: `common/model` 또는 API가 바뀌면 `contract` 라벨(§5).
6. **문서 갱신**: 결정이 생기면 `decisions.md`(D번호), 스펙이 바뀌면 SPEC 해당 절.
7. **CI 통과** + 상대방 1명 리뷰 승인.
8. **단계 끝 데모**: 둘이 함께 완료 기준을 눈으로 확인(§7).

### 테스트 종류
| 종류 | 대상 | 도구 |
|------|------|------|
| 단위 | `domain`, `common` | JUnit 5, AssertJ |
| 토폴로지 | processor | `TopologyTestDriver` (Kafka 없이) |
| 통합 | sink→MySQL/Redis, Listener | Testcontainers (Kafka, MySQL, Redis) |
| 구조(아키텍처) | 패키지 의존, 금지 API | ArchUnit |
| 계약 | 메시지 JSON 직렬화/역직렬화 | 샘플 JSON 골든 파일 테스트 |
| E2E(수동) | 전체 | docker-compose + 리플레이 데이터 |

---

## 5. Git / 협업 전략

팀 2명이므로 **GitHub Flow(단순화)**를 씁니다. `develop` 브랜치는 만들지 않습니다(2인에게는 오버헤드).

### 5-1. 브랜치
- `main`: 항상 빌드/테스트가 통과하는 상태. **직접 push 금지**(브랜치 보호).
- 작업 브랜치: `main`에서 따서 **짧게(1~3일)** 유지하고 PR로 병합.
- 이름: `<type>/<이슈번호>-<짧은-설명>`
  - 예: `feat/12-adsb-adapter`, `fix/27-redis-stale-overwrite`, `docs/31-erd`, `chore/5-gradle-setup`
  - type: `feat`, `fix`, `refactor`, `test`, `docs`, `chore`, `ci`

### 5-2. 이슈
- 모든 작업은 **이슈 하나 = 브랜치 하나 = PR 하나**.
- 이슈 템플릿: `목적 / 완료 기준(체크리스트) / 관련 스펙 절 / 영향 모듈 / 계약 변경 여부`.
- 라벨: `phase:P0`~`P6`, `app:collector|processor|sink|api|common|infra`, `contract`, `bug`, `decision-needed`.
- 마일스톤 = 단계(P0~P6). 단계 끝 데모에서 마일스톤을 닫는다.
- 이슈 크기: 1명이 1~2일 안에 끝나는 크기로 쪼갠다.

### 5-3. 커밋
- **Conventional Commits**: `feat(processor): 위치 점프 검증 추가`
  - 형식: `<type>(<scope>): <요약>` / scope = 모듈명(`collector`, `processor`, `sink`, `api`, `common`, `infra`, `docs`)
- 한 커밋 = 한 의도. "WIP", "수정" 같은 메시지는 모든 커밋이 `main`에 그대로 남으므로 push 전에 정리한다.

### 5-4. Pull Request
- **작게**: 변경 ~400줄 이하 권장. 크면 쪼갠다.
- 본문에 `Closes #이슈번호`, 변경 요약, 확인 방법(실행한 명령어), 스크린샷/로그(해당 시).
- **Merge commit**으로 병합한다(PR의 커밋을 모두 남긴다). 병합 커밋 제목은 PR 제목(Conventional Commits 형식)을 쓴다.
- 병합 조건: CI 통과 + 상대방 1명 승인 + 모든 코멘트 해결. 병합 후 브랜치 삭제.
- 작성자는 스스로 병합하지 않고 리뷰어 승인 후 병합(혼자 급할 때는 사후 리뷰 가능하나 이유를 PR에 남김).
- 리뷰 24시간 내 응답을 목표로 한다(팀 합의값).

### 5-5. 계약 변경 절차 (`common/model`, 토픽, API)
1. 이슈에 `contract` 라벨 + 변경 이유/영향 앱 명시.
2. **구현 PR 전에 먼저 합의**(이슈 댓글 또는 짧은 통화) → 합의 내용을 `decisions.md`에 D번호로 기록.
3. 호환 가능한 변경(필드 추가, 기본값 있음)을 우선한다. 호환 불가 변경은 `schema_version` 증가 + 모든 앱을 같은 PR에서 수정.
4. 샘플 JSON 골든 파일을 함께 갱신한다.
5. `contract` PR은 **작성자와 무관하게 2명 모두 확인**.

### 5-6. 팀 운영
- 주 1~2회 15분 동기화: 막힌 것 / 계약 변경 예정 / 다음 이슈.
- 결정은 **글로 남긴다**(`decisions.md`). 구두 합의는 그날 기록.

### 5-7. 문서(`docs/`) 변경 규칙
- `docs/`의 모든 변경은 **사람이 확인**하고 승인한다. `docs/`는 CODEOWNERS로 지정되어 있어 코드 소유자(2인)의 승인이 있어야 병합된다.
- AI 코딩 도구는 사람의 명시적 지시나 승인 없이 `docs/`를 수정하지 않는다(저장소 루트 `AGENTS.md`). 코드와 문서가 어긋나면 문서를 고치지 않고 어긋난 내용과 수정안을 보고한다.
- 문서 변경은 가능하면 코드 변경과 분리해 `docs:` 커밋 또는 별도 PR로 올린다.
- 결정이 바뀌면 `decisions.md`의 기존 항목을 지우지 않고 새 번호로 추가한다.
- 스키마를 바꿀 때는 `infra/mysql/init/01_schema.sql`, `docs/schema/scope1090-schema.sql`, `docs/schema/DB-GUIDE.md`를 같은 PR에서 함께 고친다.

### 5-8. 저장소 구조와 파일
```
.github/
  workflows/ci.yml
  PULL_REQUEST_TEMPLATE.md
  ISSUE_TEMPLATE/{feature.md,bug.md,decision.md}
  CODEOWNERS
docs/    decisions.md, SPEC.md, CONVENTIONS.md, verify-*.md, schema/(ERD, DDL, DB 가이드)
```

---

## 6. CI로 규칙 강제하기 (질문: "CI로 자체 규칙 테스트 되나?" → **됩니다**)

### 6-1. GitHub Actions 파이프라인 (PR마다)
| 단계 | 내용 | 실패 시 |
|------|------|---------|
| build | `./gradlew build` (컴파일 + 단위/아키텍처 테스트) | 병합 차단 |
| format | `spotlessCheck` | 병합 차단 |
| 통합 테스트 | Testcontainers (Docker 필요 → GitHub 호스트 러너는 기본 지원) | 병합 차단 |
| 비밀값 | gitleaks | 병합 차단 |
| 의존성 | Dependabot(알림) | 경고 |
| PR 규칙 | 제목이 Conventional Commits 형식인지 검사 | 병합 차단(선택) |

브랜치 보호에서 위 체크를 **required status check**로 지정하면 통과 전에는 병합 버튼이 막힙니다.

### 6-2. ArchUnit으로 "구조 규칙"을 테스트로 만들기
ArchUnit은 JUnit 테스트 안에서 **패키지 의존 방향과 금지 호출**을 검사합니다. 위 규칙을 이렇게 옮깁니다. (개념 예시이며 프로젝트 생성 후 실제로 돌려서 확인합니다.)

```java
@AnalyzeClasses(packages = "org.teamerum")
class ArchitectureTest {

  // 규칙 7-1: domain은 프레임워크를 몰라야 한다
  @ArchTest
  static final ArchRule domain_is_pure =
      noClasses().that().resideInAPackage("..domain..")
          .should().dependOnClassesThat().resideInAnyPackage(
              "org.springframework..", "org.apache.kafka..",
              "java.sql..", "javax.sql..", "redis.clients..", "io.lettuce..");

  // 규칙 7-2: domain이 adapter를 호출하지 않는다
  @ArchTest
  static final ArchRule domain_not_depend_on_adapter =
      noClasses().that().resideInAPackage("..domain..")
          .should().dependOnClassesThat().resideInAPackage("..adapter..");

  // 규칙 4: 벽시계 금지 (processor)
  @ArchTest
  static final ArchRule processor_no_wall_clock =
      noClasses().that().resideInAPackage("org.teamerum.processor..")
          .should().callMethod(System.class, "currentTimeMillis")
          .orShould().callMethod(java.time.Instant.class, "now")
          .orShould().callMethod(java.time.LocalDateTime.class, "now");

  // 앱 간 의존 금지
  @ArchTest
  static final ArchRule apps_independent =
      slices().matching("org.teamerum.(*)..").should().notDependOnEachOther()
          .ignoreDependency(/* 각 앱 → common 은 허용 */ ...);

  // common에는 Spring이 없다
  @ArchTest
  static final ArchRule common_no_spring =
      noClasses().that().resideInAPackage("org.teamerum.common..")
          .should().dependOnClassesThat().resideInAPackage("org.springframework..");

  // 이름 규칙: ~Writer/~Reader 인터페이스는 port 패키지에
  @ArchTest
  static final ArchRule ports_are_interfaces =
      classes().that().haveSimpleNameEndingWith("Writer").and().resideInAPackage("..port..")
          .should().beInterfaces();

  // api는 쓰기 포트를 쓰지 않는다 (CQRS 분리). 이상 조사 결과 저장 전용 포트(EventAnalysisWriter)만 예외
  @ArchTest
  static final ArchRule api_no_writers =
      noClasses().that().resideInAPackage("org.teamerum.api..")
          .should().dependOnClassesThat(
              JavaClass.Predicates.simpleNameEndingWith("Writer")
                  .and(DescribedPredicate.not(JavaClass.Predicates.simpleName("EventAnalysisWriter"))));

  // LLM이 호출하는 도구는 읽기 전용이다. 쓰기 포트에 의존하지 않는다
  @ArchTest
  static final ArchRule agent_tools_do_not_write =
      noClasses().that().resideInAPackage("..agent.tool..")
          .should().dependOnClassesThat().haveSimpleName("EventAnalysisWriter");
}
```

### 6-3. 그 밖에 자동으로 강제할 수 있는 것
- **Gradle 의존성 규칙**: 앱 모듈의 `build.gradle`에서 다른 앱 모듈을 의존하면 실패하도록 검사하는 간단한 Gradle 태스크(또는 ArchUnit으로 대체).
- **계약 골든 파일 테스트**: `common/model` JSON 직렬화 결과를 `testdata/contract/*.json`과 비교 → 형식이 바뀌면 테스트가 깨져 `contract` PR을 강제.
- **CODEOWNERS**: `common/`, `infra/`, `.github/` 변경 시 두 명 모두 자동 리뷰 요청.
- **PR 템플릿 체크리스트**: 자동 강제는 아니지만 빠뜨림 방지.
- **단위 접미어 검사**: `*_ft`, `*_kt`, `*_ms` 패턴의 필드명 테스트(리플렉션) — 선택.

> 한계: CI는 "구조/형식/테스트 통과"를 막아 줄 뿐 로직이 맞는지는 테스트 품질에 달려 있습니다. 규칙을 하나 추가할 때마다 "이 규칙을 어기는 코드를 일부러 넣으면 CI가 실패하는가?"를 한 번 확인합니다.

---

## 7. 단계(P0~P6)와 완료 기준 연결
각 단계의 상세 완료 기준은 SPEC의 단계 절을 따르되, 공통으로 다음을 만족해야 마일스톤을 닫습니다.
- 데모(둘이 함께 실행)
- CI 초록
- `decisions.md` 최신화
- 알려진 한계 목록 갱신

| 단계 | 핵심 | 주의 |
|------|------|------|
| P0 | Gradle 멀티모듈, docker-compose, 토픽 스크립트, `common` record, CI/ArchUnit 뼈대 | **CI와 구조 테스트를 가장 먼저** 만든다 |
| P1 | 수집→raw→(통과 처리)→state→Redis→지도 | 가장 단순한 한 줄 |
| P2 | 검증/정제/지오펜스/이벤트 | 순수 도메인 테스트 우선 |
| P3 | 이력 저장(MySQL), 이력/이벤트 API, 파티션 관리 | 멱등 테스트, 지연 측정 |
| P4 | 부하/재처리/관측, 병목 기록 | INSERT 지연, lag, 조회 지연 측정 기록 |
| P5 | AI Agent | 읽기 전용, 수치 검증, 평가셋 ≥30 |
| P6 | 로그인 | 레이어드 |

---

## 8. AI에게 코드를 맡길 때
1. **모듈 하나**, 관련 **스펙 절**, **`common` 코드**만 넘긴다. (전체 저장소를 넘기지 않는다.)
2. 이 `CONVENTIONS.md`의 §1~§3(특히 의존 방향/시간 주입/멱등/단위 이름)을 항상 함께 넘긴다.
3. 요청에 **완료 기준과 테스트**를 포함한다: "도메인 단위 테스트 + 멱등 테스트 포함, ArchUnit 통과".
4. AI가 `common` 형식을 바꾸자고 제안하면 코드로 받지 말고 §5-5 계약 변경 절차를 따른다.
5. 생성된 코드는 **반드시 로컬에서 빌드/테스트를 돌려 본 후** PR을 올린다. AI가 "통과할 것"이라고 말하는 것은 검증이 아니다.
6. 라이브러리 버전/API는 AI가 틀리기 쉬우므로 공식 문서와 대조한다(특히 Kafka Streams, Spring Kafka).
7. 비밀값(API 키)을 프롬프트에 붙여넣지 않는다.

