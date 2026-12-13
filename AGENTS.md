# AGENTS.md — AI 코딩 도구 규칙

이 저장소에서 작업하는 AI 코딩 도구는 아래 규칙을 따른다.

1. `docs/` 아래 파일(`SPEC.md`, `decisions.md`, `CONVENTIONS.md`, `schema/`)은 **사람의 명시적 지시나 승인 없이 수정하지 않는다.**
2. 코드와 문서가 어긋나면 문서를 고치지 않고, 어긋난 위치와 수정안을 작업 결과에 적어 보고한다.
3. 설계는 `docs/SPEC.md`, 규칙은 `docs/CONVENTIONS.md`, 결정은 `docs/decisions.md`를 따른다. 충돌하면 `decisions.md`의 최신 번호가 우선한다.
4. 구조 규칙: `common`은 Spring에 의존하지 않고, 앱 모듈끼리 서로 의존하지 않으며, `domain` 패키지는 프레임워크를 import하지 않는다.
5. 계약(`common/model`, 토픽, API) 변경은 `contract` 라벨과 두 명의 확인이 필요하므로 임의로 바꾸지 않는다.
6. `.env`와 비밀값을 읽거나 출력하거나 커밋하지 않는다.
7. 스키마를 바꿀 때는 `infra/mysql/init/01_schema.sql`만 먼저 제안하고, `docs/schema/` 수정은 승인을 받은 뒤 한다.
