#!/usr/bin/env bash
# Restore only to a new isolated database, never switch or modify the running app.
set -euo pipefail
: "${1:?Usage: restore.sh encrypted.dump.gpg NEW_DATABASE_NAME}"
: "${2:?Specify a NEW database name}"
restore_database="$2"
[[ "$restore_database" =~ ^yolchi_restore_[a-zA-Z0-9_]+$ ]] || { printf '%s\n' 'Name must start with yolchi_restore_' >&2; exit 2; }
[[ -f "$1" && -s "$1" ]] || { printf '%s\n' 'Backup file is missing or empty.' >&2; exit 2; }
backup_container="${YOLCHI_BACKUP_POSTGRES_CONTAINER:-yolchi-bot-postgres-1}"
backup_user="${YOLCHI_BACKUP_DB_USER:-yolchi}"
gpg_command="${YOLCHI_GPG_COMMAND:-gpg}"
command -v "$gpg_command" >/dev/null || { printf '%s\n' 'GPG is unavailable.' >&2; exit 2; }
# Validate the encrypted dump before creating a database; GPG integrity is checked by decryption.
"$gpg_command" --batch --decrypt "$1" | docker exec -i "$backup_container" pg_restore --list >/dev/null
docker exec -i "$backup_container" createdb -U "$backup_user" "$restore_database"
if ! "$gpg_command" --batch --decrypt "$1" | docker exec -i "$backup_container" pg_restore -U "$backup_user" -d "$restore_database" --no-owner --no-privileges --exit-on-error; then
 printf 'Restore failed. Isolated database %s was left for inspection; application was not switched.\n' "$restore_database" >&2
 exit 1
fi
printf 'Restored into isolated database %s. Application has NOT been switched.\n' "$restore_database"
printf '%s\n' 'Payload keys and Userbot session require a separate recovery plan.'
