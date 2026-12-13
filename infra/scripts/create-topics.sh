#!/usr/bin/env bash
# 토픽 생성 (SPEC 7.1). 파티션 수는 처음 값을 유지한다(변경하면 키→파티션 매핑이 바뀜).
# 사용: (infra 폴더에서)  ./scripts/create-topics.sh
set -euo pipefail

KAFKA="docker exec scope1090-kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka:9092"
DAY=86400000

create() {  # name partitions config...
  local name=$1 partitions=$2; shift 2
  local cfg=()
  for c in "$@"; do cfg+=(--config "$c"); done
  $KAFKA --create --if-not-exists --topic "$name" --partitions "$partitions" --replication-factor 1 "${cfg[@]}"
}

create aircraft.raw    12 "retention.ms=$((3*DAY))"
create aircraft.clean  12 "retention.ms=$((3*DAY))"
create aircraft.state  12 "cleanup.policy=compact"
create aircraft.events 6  "retention.ms=$((7*DAY))"
create aircraft.dlq    3  "retention.ms=$((14*DAY))"

$KAFKA --list
