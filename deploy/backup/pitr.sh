#!/bin/sh
# Point-in-time recovery of PostgreSQL (docs/backups.md, "Point-in-time recovery"): restores the newest base backup
# made before the target, replays the uploaded WAL up to the target, then re-applies the deletion journal and the
# retention periods (reapply.sh). ClickHouse is not touched.
#
#   pitr.sh 'YYYY-MM-DD HH:MM[:SS]'      (UTC)
#
# Run it with the postgres service stopped and its volume at /var/lib/postgresql:
#   docker compose ... stop web backend postgres
#   docker compose ... run --rm --no-deps -v /path/to/age.key:/run/age.key:ro -e BACKUP_AGE_IDENTITY=/run/age.key \
#     -v openmetrics-prod_postgres-data:/var/lib/postgresql backup pitr.sh '2026-12-28 14:05'
#   docker compose ... up -d postgres backend web
# The data directory it replaces is kept beside it as before-pitr-<stamp>; delete it once the result is checked.
# Recovery runs in this container, with the same PostgreSQL version as the server, and stops when the server has
# promoted at the target. A target after the newest uploaded WAL fails: PostgreSQL refuses to end recovery early.
# Prints how long each step took. Settings: those of restore.sh; BACKUP_PITR_TIMEOUT (seconds, default 3600).
set -eu
# BusyBox ash, the image's shell, has pipefail.
# shellcheck disable=SC3040
set -o pipefail

target="${1:?usage: pitr.sh 'YYYY-MM-DD HH:MM[:SS]' (UTC)}"
echo "$target" | grep -Eq '^[0-9]{4}-[0-9]{2}-[0-9]{2}[ T][0-9]{2}:[0-9]{2}(:[0-9]{2})?$' \
  || { echo "pitr.sh: the target must be 'YYYY-MM-DD HH:MM[:SS]' in UTC, not '$target'" >&2; exit 2; }
target="$(echo "$target" | tr T ' ')"
[ "${#target}" -eq 16 ] && target="$target:00"
# The base backups' stamps (YYYY-MM-DDTHHMMSSZ) for the same moment.
target_stamp="$(echo "$target" | sed 's/ /T/; s/://g')Z"

bucket="s3://${BACKUP_S3_BUCKET:?}"
identity="${BACKUP_AGE_IDENTITY:?the file with the age private key}"
data="${PGDATA:?}"
root="$(dirname "$data")"
wal_dir="$root/pitr-wal"
work="$(mktemp -d)"
started="$(date +%s)"
step_started="$started"
server=""
cleanup() {
  [ -z "$server" ] || { gosu postgres pg_ctl -D "$data" stop -m immediate >/dev/null 2>&1 || true; }
  rm -rf "$work" "$wal_dir"
}
trap cleanup EXIT

log() { echo "[pitr $(date -u +%H:%M:%S)] $*"; }
fail() { echo "[pitr $(date -u +%H:%M:%S)] FAILED: $*" >&2; [ ! -f "$work/postgres.log" ] || tail -n 20 "$work/postgres.log" >&2; exit 1; }
step() { now="$(date +%s)"; log "$1 ($((now - step_started)) s)"; step_started="$now"; }
s3() { aws --endpoint-url "${BACKUP_S3_ENDPOINT:?}" s3 "$@"; }
decrypt() { age -d -i "$identity"; }
local_psql() { psql -h /tmp -U "${PGUSER:-openmetrics}" -d postgres -v ON_ERROR_STOP=1 -qtAX "$@"; }

[ -r "$identity" ] || fail "cannot read $identity"
[ -d "$root" ] || fail "mount the postgres volume at $(dirname "$root")"
if pg_isready -q -h "${PGHOST:-postgres}" -t 2 2>/dev/null; then fail "PostgreSQL at ${PGHOST:-postgres} is running: stop it first"; fi

# --- Choose: the newest base backup that started before the target ---
base="$(s3 ls "$bucket/base/" | awk -v target="$target_stamp" '{ key = $NF; if (substr(key, 1, 18) < target) print key }' \
  | sort | tail -n 1)"
[ -n "$base" ] || fail "no base backup before $target UTC"
start_wal="$(echo "$base" | sed -n 's/^[^_]*_\([0-9A-F]\{24\}\)\..*$/\1/p')"
[ -n "$(s3 ls "$bucket/journal/")" ] || fail "no deletion journal"
log "Target: $target UTC"
log "Base backup: base/$base (WAL from $start_wal)"

# --- The base backup, in place of the data directory ---
if [ -n "$(ls -A "$data" 2>/dev/null)" ]; then
  kept="$root/before-pitr-$(date -u +%Y-%m-%dT%H%M%SZ)"
  mv "$data" "$kept"
  log "The current data directory is kept as $kept"
fi
mkdir -p "$data"
s3 cp --only-show-errors "$bucket/base/$base" - | decrypt | gunzip | tar -C "$data" -xf - || fail "download of the base backup"
step "Base backup downloaded and unpacked"

# --- The WAL from the base backup on, and every timeline history ---
mkdir -p "$wal_dir"
s3 ls "$bucket/wal/" | awk -v start="$start_wal" '{ key = $NF; if (key ~ /\.history\./ || substr(key, 1, 24) >= start) print key }' \
  > "$work/wal.txt"
[ -s "$work/wal.txt" ] || fail "no WAL from $start_wal on"
while read -r key; do
  s3 cp --only-show-errors "$bucket/wal/$key" - | decrypt | gunzip > "$wal_dir/${key%.gz.age}" || fail "download of wal/$key"
done < "$work/wal.txt"
step "$(wc -l < "$work/wal.txt" | tr -d ' ') WAL file(s) downloaded"

# --- Recovery to the target ---
chown -R postgres:postgres "$data" "$wal_dir"
chmod 700 "$data"
rm -f "$data/postmaster.pid"
cat >> "$data/postgresql.auto.conf" <<EOF
restore_command = 'cp $wal_dir/%f %p'
recovery_target_time = '$target+00'
recovery_target_action = 'promote'
EOF
touch "$data/recovery.signal"
chown postgres:postgres "$data/recovery.signal" "$data/postgresql.auto.conf"
# Archiving stays on, as on the server, so that the new timeline's history reaches /wal and object storage.
gosu postgres postgres -D "$data" -c listen_addresses= -c unix_socket_directories=/tmp \
  -c hba_file="$data/pg_hba.conf" -c archive_mode=on \
  -c "archive_command=if [ -f /wal/%f ]; then cmp -s %p /wal/%f; else cp %p /wal/%f.tmp && mv /wal/%f.tmp /wal/%f; fi" \
  > "$work/postgres.log" 2>&1 &
server=$!
deadline=$(($(date +%s) + ${BACKUP_PITR_TIMEOUT:-3600}))
until [ "$(local_psql -c 'SELECT pg_is_in_recovery()' 2>/dev/null)" = f ]; do
  kill -0 "$server" 2>/dev/null || { server=""; fail "PostgreSQL stopped during recovery"; }
  [ "$(date +%s)" -lt "$deadline" ] || fail "recovery did not finish within ${BACKUP_PITR_TIMEOUT:-3600} s"
  sleep 1
done
stopped="$(grep -o 'recovery stopping [^"]*' "$work/postgres.log" | tail -n 1 || true)"
step "Recovered to the target${stopped:+: $stopped}"
local_psql -c 'ALTER SYSTEM RESET restore_command' -c 'ALTER SYSTEM RESET recovery_target_time' \
  -c 'ALTER SYSTEM RESET recovery_target_action' >/dev/null

# --- The deletion journal and the retention periods ---
PGHOST=/tmp PGUSER="${PGUSER:-openmetrics}" PGDATABASE="${PGDATABASE:-openmetrics}" reapply.sh || fail "re-applying the deletion journal and the retention periods"
step "Deletion journal and retention periods re-applied"

gosu postgres pg_ctl -D "$data" stop -m fast -w >/dev/null || fail "stopping the recovered server"
server=""
log "Point-in-time recovery finished in $(($(date +%s) - started)) s. Start the postgres service, then run backup.sh for a base backup on the new timeline."
