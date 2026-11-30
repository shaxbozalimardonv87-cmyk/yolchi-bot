#!/usr/bin/env bash
set -euo pipefail
POC_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
compose=(docker compose -f "$POC_ROOT/compose.poc.yml")
"${compose[@]}" run --rm runner mvn -B -q test-compile dependency:build-classpath -Dmdep.outputFile=target/test-classpath.txt
for broker in kafka rabbit; do
  for point in after-db after-broker; do
    POC_RUN_ID="$(uuidgen | tr '[:upper:]' '[:lower:]')"
    POC_CONTAINER="yolchi-poc-crash-$broker-$point"
    "${compose[@]}" run -d --name "$POC_CONTAINER" runner bash -lc \
      'exec java -cp "target/test-classes:target/classes:$(cat target/test-classpath.txt)" uz.yolchi.poc.CrashSeedMain "$@"' \
      -- "$POC_RUN_ID" "$broker" "$point" >/dev/null
    ready=false
    for attempt in {1..60}; do
      if docker logs "$POC_CONTAINER" 2>&1 | grep -q 'POC_CRASH_SEED_READY'; then ready=true; break; fi
      sleep 1
    done
    if [[ "$ready" != true ]]; then
      printf 'Seed did not become ready; inspect dedicated container %s\n' "$POC_CONTAINER" >&2
      exit 1
    fi
    docker kill --signal=KILL "$POC_CONTAINER" >/dev/null
    docker rm "$POC_CONTAINER" >/dev/null
    "$POC_ROOT/scripts/poc.sh" bench --broker="$broker" --run-id="$POC_RUN_ID" --recover=true \
      --report="reports/crash-$broker-$point.json"
  done
done
