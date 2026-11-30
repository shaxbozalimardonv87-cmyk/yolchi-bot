#!/usr/bin/env bash
set -euo pipefail
POC_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
compose=(docker compose -f "$POC_ROOT/compose.poc.yml")
case "${1:-help}" in
  up) "${compose[@]}" up -d postgres kafka rabbitmq ;;
  stop) "${compose[@]}" stop postgres kafka rabbitmq ;;
  test) "${compose[@]}" run --rm runner mvn -B -q -Dyolchi.main=uz.yolchi.poc.PocApplication verify ;;
  native)
    "${compose[@]}" run --rm runner mvn -B -q -Ptdlight -Dpoc.build.directory=target-native compile exec:java \
      -Dexec.mainClass=uz.yolchi.poc.telegram.TdLightProbe -Dexec.args=--native-check ;;
  observe)
    "${compose[@]}" run --rm runner mvn -B -q -Ptdlight -Dpoc.build.directory=target-native compile exec:java \
      -Dexec.mainClass=uz.yolchi.poc.telegram.TdLightProbe ;;
  bench)
    shift
    "${compose[@]}" run --rm runner java -Xms256m -Xmx768m -jar target/yolchi-poc-0.1.0-SNAPSHOT.jar "$@" ;;
  full)
    mkdir -p "$POC_ROOT/reports"
    "${compose[@]}" run --rm runner mvn -B -q -Dyolchi.main=uz.yolchi.poc.PocApplication verify
    for broker in kafka rabbit; do
      "$0" bench --broker="$broker" --rate=200 --duration=1800 --report="reports/$broker-200-1800.json"
      "$0" bench --broker="$broker" --rate=300 --duration=60 --report="reports/$broker-300-60.json"
      "$0" bench --broker="$broker" --rate=300 --duration=60 --mix=all-customers --report="reports/$broker-all-customers-300-60.json"
      "$0" bench --broker="$broker" --profile=burst --report="reports/$broker-burst.json"
    done ;;
  *) printf '%s\n' 'Usage: bash scripts/poc.sh up|test|native|observe|bench|full|stop' 'Examples: bench --broker=kafka --rate=100 --duration=10' ;;
esac
