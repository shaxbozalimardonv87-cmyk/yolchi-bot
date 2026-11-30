#!/usr/bin/env bash
# Encrypted database backup; payload keys and TDLib session are intentionally excluded.
set -euo pipefail
umask 077
YOLCHI_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
: "${YOLCHI_BACKUP_RECIPIENT:?Set a trusted GPG recipient fingerprint}"
backup_database="${YOLCHI_BACKUP_DB:-yolchi_pilot}"
backup_container="${YOLCHI_BACKUP_POSTGRES_CONTAINER:-yolchi-bot-postgres-1}"
backup_user="${YOLCHI_BACKUP_DB_USER:-yolchi}"
gpg_command="${YOLCHI_GPG_COMMAND:-gpg}"
backup_dir="${YOLCHI_BACKUP_DIR:-$YOLCHI_ROOT/backups}"
[[ "$backup_database" =~ ^[a-zA-Z_][a-zA-Z0-9_]*$ ]] || { printf '%s\n' 'Invalid source database name.' >&2; exit 2; }
command -v "$gpg_command" >/dev/null || { printf '%s\n' 'GPG is unavailable.' >&2; exit 2; }
mkdir -p "$backup_dir"
chmod 700 "$backup_dir"
backup_file="$backup_dir/yolchi-${backup_database}-$(date -u +%Y%m%dT%H%M%SZ)-$$.dump.gpg"
partial="${backup_file}.partial"
trap 'rm -f "$partial"' EXIT
# pipefail ensures a failed dump or encryption never appears as a completed backup.
docker exec -i "$backup_container" pg_dump -U "$backup_user" -d "$backup_database" -Fc | "$gpg_command" --batch --yes --trust-model always --encrypt --recipient "$YOLCHI_BACKUP_RECIPIENT" --output "$partial"
[[ -s "$partial" ]] || { printf '%s\n' 'Backup is empty.' >&2; exit 1; }
mv "$partial" "$backup_file"
printf 'Encrypted database backup: %s\n' "$backup_file"
printf '%s\n' 'Payload keys and the Userbot session are NOT included; this is not complete disaster recovery.'
