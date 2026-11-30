#!/usr/bin/env bash
# Dedicated synthetic databases only. Both real Telegram network switches stay disabled.
set -euo pipefail
YOLCHI_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$YOLCHI_ROOT"
poc=(docker compose -f compose.poc.yml)
runner=("${poc[@]}" run --rm -e YOLCHI_DB_USER=yolchi_poc -e YOLCHI_DB_PASSWORD=local_poc_only -e YOLCHI_OWNER_ID=1001 -e TELEGRAM_BOT_TOKEN=LOCAL_SYNTHETIC_TEST_TOKEN -e YOLCHI_TELEGRAM_ENABLED=false -e YOLCHI_BOT_ENABLED=false)
database() {
  local name="$1"
  [[ "$name" =~ ^yolchi_[a-z0-9_]+_test$ ]] || exit 2
  if [[ "$("${poc[@]}" exec -T postgres psql -U yolchi_poc -d yolchi_poc -Atc "select 1 from pg_database where datname='$name'")" != 1 ]]; then
    "${poc[@]}" exec -T postgres createdb -U yolchi_poc "$name"
  fi
}
up() { "${poc[@]}" up -d --wait postgres kafka rabbitmq; }
unit() {
  database yolchi_app_test
  "${runner[@]}" -e YOLCHI_APP_TEST=true -e YOLCHI_DB_URL=jdbc:postgresql://postgres:5432/yolchi_app_test -e YOLCHI_KEY_DIR=/workspace/.local/app-test-keys runner mvn -B -q -Ptdlight -Dpoc.build.directory=target-finaltest test
}
ui() {
  database yolchi_ui_test
  docker run --rm -v "$YOLCHI_ROOT:/workspace" -w /workspace/frontend node:22-bookworm-slim sh -c 'npm ci --ignore-scripts && npm run build && mkdir -p ../src/main/resources/static && cp -R dist/. ../src/main/resources/static/'
  docker compose -f compose.test.yml up -d app-test
  for ((i=0;i<60;i++)); do if curl -fsS http://127.0.0.1:18088/ >/dev/null; then break; fi; sleep 1; done
  (cd ui-tests; npm ci --ignore-scripts; YOLCHI_UI_URL=http://127.0.0.1:18088 YOLCHI_BROWSER_CHANNEL="${YOLCHI_BROWSER_CHANNEL:-chrome}" npm test)
}
load() {
  database yolchi_load_test
  # Sequential runs share only this dedicated load database; never run concurrently.
  for spec in '200 1800 mixed false application-200-1800.json' '300 60 mixed false application-300-60.json' '300 60 customers false application-customers-300-60.json' '200 120 mixed true application-burst.json'; do
    read -r rate duration mix burst report <<< "$spec"
    if [[ "${YOLCHI_SKIP_LONG_TEST:-false}" == true && "$duration" == 1800 ]]; then continue; fi
    docker compose -f compose.load.yml run --rm --name yolchi-app-load -e YOLCHI_LOAD_RATE="$rate" -e YOLCHI_LOAD_SECONDS="$duration" -e YOLCHI_LOAD_MIX="$mix" -e YOLCHI_LOAD_BURST="$burst" -e YOLCHI_LOAD_REPORT="reports/$report" load mvn -B -q -Ptdlight -Dpoc.build.directory=target-load test-compile exec:java -Dexec.classpathScope=test -Dexec.mainClass=uz.yolchi.testing.ApplicationLoad
  done
}
case "${1:-help}" in
  unit) up; unit ;;
  ui) up; ui ;;
  load) up; load ;;
  short-load) export YOLCHI_SKIP_LONG_TEST=true; up; load ;;
  all) up; unit; ui; bash scripts/local-crash-test.sh; bash scripts/local-broker-tests.sh; load ;;
  *) printf '%s\n' 'Usage: bash scripts/local-tests.sh unit|ui|load|all' 'UI requires local Google Chrome, Node 22 and Docker. Real Telegram is never used.' ;;
esac
