Closes #

## 변경 내용


## 확인 방법 (실행한 명령어/결과)


## 체크리스트
- [ ] 단위 테스트 추가/수정 (규칙은 테스트 먼저)
- [ ] 앱 단독으로 확인함 (콘솔 컨슈머 / redis-cli / curl / MySQL 쿼리)
- [ ] 싱크 변경이면 같은 입력 2회 처리 멱등 테스트
- [ ] `common/model`, 토픽, API 변경 없음 — 있으면 `contract` 라벨 + 사전 합의 링크:
- [ ] 결정이 생겼으면 `docs/decisions.md`, 스펙이 바뀌었으면 `docs/SPEC.md` 갱신
- [ ] CI 통과
