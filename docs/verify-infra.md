# infra 관측성 확인

prometheus, grafana, kafka-exporter 기동과 수집 확인 방법입니다(SPEC 8장, 11장).

## 기동

```bash
cd infra
docker compose --env-file ../.env up -d
```

앱 4개는 호스트에서 `gradle bootRun`으로 실행합니다. prometheus는 `host.docker.internal:8080~8083`의 `/actuator/prometheus`와 `kafka-exporter:9308`을 15초 간격으로 수집합니다.

## 확인

- Prometheus targets: http://localhost:9090/targets 에서 collector, processor, sink, api, kafka-exporter가 UP
- Grafana: http://localhost:3000 (기본 계정 admin/admin) 에서 대시보드 `scope1090 개요`
- 패널: 토픽별 처리량, 컨슈머 그룹별 lag, DLQ 토픽 유입, reason별 제외 건수, MySQL 배치 크기, MySQL 쓰기 지연, 이벤트 발행, WebSocket 세션 수, 추적 항공기 수, 종단 지연 p50/p95/p99

```bash
curl -s localhost:9090/api/v1/targets
curl -s -G localhost:9090/api/v1/query --data-urlencode 'query=kafka_brokers'
```

## 한계

- 종단 지연 패널은 `emit_wall_ms` 헤더가 있는 상태가 delta로 나간 뒤에야 값이 생깁니다.
- `processor_events_total`은 이벤트가 발행되기 전에는 값이 0입니다.
