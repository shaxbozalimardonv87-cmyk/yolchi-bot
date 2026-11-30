#!/usr/bin/env bash
# Production broker adapters, synthetic databases, DB fallback timer disabled by the harness.
set -euo pipefail
YOLCHI_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$YOLCHI_ROOT"
compose=(docker compose -f compose.poc.yml)
"${compose[@]}" up -d --wait postgres kafka rabbitmq
for ((attempt=0;attempt<30;attempt++)); do
  if "${compose[@]}" exec -T kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server localhost:29092 --list >/dev/null 2>&1; then break; fi
  sleep 2
done
"${compose[@]}" exec -T kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server localhost:29092 --create --if-not-exists --topic yolchi-ingress --partitions 3 --replication-factor 1
for broker in kafka rabbit; do
  test_database="yolchi_${broker}_$(date -u +%Y%m%d%H%M%S)_test"
  "${compose[@]}" exec -T postgres createdb -U yolchi_poc "$test_database"
  "${compose[@]}" run --rm \
    -e YOLCHI_LOCAL_RECOVERY=true -e YOLCHI_RECOVERY_MODE=broker -e "YOLCHI_BROKER=$broker" \
    -e YOLCHI_KAFKA_SERVERS=kafka:29092 -e YOLCHI_RABBIT_URI=amqp://yolchi_poc:local_poc_only@rabbitmq:5672 \
    -e "YOLCHI_DB_URL=jdbc:postgresql://postgres:5432/$test_database" \
    -e YOLCHI_DB_USER=yolchi_poc -e YOLCHI_DB_PASSWORD=local_poc_only \
    -e YOLCHI_OWNER_ID=1001 -e TELEGRAM_BOT_TOKEN=LOCAL_SYNTHETIC_TEST_TOKEN \
    -e YOLCHI_KEY_DIR=/tmp/broker-test-keys -e YOLCHI_TELEGRAM_ENABLED=false -e YOLCHI_BOT_ENABLED=false \
    runner mvn -B -q -Ptdlight -Dpoc.build.directory=target-recovery test-compile exec:java \
    -Dexec.classpathScope=test -Dexec.mainClass=uz.yolchi.testing.RecoveryHarness
done
