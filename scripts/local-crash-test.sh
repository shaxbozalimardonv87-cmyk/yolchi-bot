#!/usr/bin/env bash
# Fresh synthetic database on every run. Never uses production or Telegram.
set -euo pipefail
YOLCHI_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$YOLCHI_ROOT"
test_database="yolchi_recovery_$(date -u +%Y%m%d%H%M%S)_test"
compose=(docker compose -f compose.poc.yml)
"${compose[@]}" up -d --wait postgres
"${compose[@]}" exec -T postgres createdb -U yolchi_poc "$test_database"
for mode in admit send verify; do
  case "$mode" in admit) expected=77 ;; send) expected=78 ;; verify) expected=0 ;; esac
  set +e
  "${compose[@]}" run --rm \
    -e YOLCHI_LOCAL_RECOVERY=true -e YOLCHI_RECOVERY_MODE="$mode" \
    -e "YOLCHI_DB_URL=jdbc:postgresql://postgres:5432/$test_database" \
    -e YOLCHI_DB_USER=yolchi_poc -e YOLCHI_DB_PASSWORD=local_poc_only \
    -e YOLCHI_OWNER_ID=1001 -e TELEGRAM_BOT_TOKEN=LOCAL_SYNTHETIC_TEST_TOKEN \
    -e "YOLCHI_KEY_DIR=/workspace/.local/$test_database-keys" \
    -e YOLCHI_TELEGRAM_ENABLED=false -e YOLCHI_BOT_ENABLED=false \
    runner mvn -B -q -Ptdlight -Dpoc.build.directory=target-recovery test-compile exec:java \
    -Dexec.classpathScope=test -Dexec.mainClass=uz.yolchi.testing.RecoveryHarness
  actual=$?
  set -e
  if [[ "$actual" != "$expected" ]]; then
    printf 'Recovery stage %s: expected exit %s, actual %s\n' "$mode" "$expected" "$actual"
    exit 1
  fi
done
printf 'Recovery report: %s/reports/application-crash.json\n' "$YOLCHI_ROOT"
