#!/bin/sh
set -eu
export GF_SECURITY_ADMIN_PASSWORD="${GF_SECURITY_ADMIN_PASSWORD:-${GRAFANA_ADMIN_PASSWORD:-}}"
if [ "${#GF_SECURITY_ADMIN_PASSWORD}" -lt 16 ] || [ "$GF_SECURITY_ADMIN_PASSWORD" = "local-change-before-use" ]; then
  echo "Set a strong Grafana password in .env.grafana before starting monitoring." >&2
  exit 1
fi
unset GRAFANA_ADMIN_PASSWORD
exec /run.sh "$@"
