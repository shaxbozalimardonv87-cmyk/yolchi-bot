#!/usr/bin/env bash
set -euo pipefail
YOLCHI_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
compose=(docker compose --env-file "$YOLCHI_ROOT/.env.bot" -f "$YOLCHI_ROOT/compose.yml")
case "${1:-help}" in
 build) "${compose[@]}" build app ;;
 start) "${compose[@]}" up -d postgres redis app ;;
 https) "${compose[@]}" --profile https up -d caddy ;;
 monitor) "${compose[@]}" --profile monitoring up -d prometheus grafana ;;
 login) "${compose[@]}" stop app; "${compose[@]}" run --rm -it -e YOLCHI_TELEGRAM_ENABLED=true app ;;
 stop) "${compose[@]}" stop app caddy ;;
 status) "${compose[@]}" ps ;;
 *) printf '%s\n' 'Usage: bash scripts/bot.sh build|start|https|monitor|login|stop|status' ;;
esac
