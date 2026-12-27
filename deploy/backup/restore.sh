#!/bin/sh
# Restores PostgreSQL and ClickHouse from the backups in object storage, then re-applies the deletion journal and the
# sites' retention periods (docs/backups.md, "Restore"). Stop the web app and the backend first: the databases are replaced.
#
#   restore.sh [TARGET]
#
# TARGET is a stamp (2026-12-24T023000Z) or a date (2026-12-24): the newest backups at or before it are restored.
# Without it, the newest ones. The journal and the retention periods are always the newest, so that deletions made
# and retention periods lowered after the restored backups are carried out again. BACKUP_AGE_IDENTITY names the file with the age private key; the other settings are those of
# backup.sh. Prints how long each step took.
set -eu
# BusyBox ash, the image's shell, has pipefail.
# shellcheck disable=SC3040
set -o pipefail

bucket="s3://${BACKUP_S3_BUCKET:?}"
identity="${BACKUP_AGE_IDENTITY:?the file with the age private key}"
target="${1:-9999}"
[ "${#target}" -eq 10 ] && target="${target}T999999Z"
backups=/backups
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
started="$(date +%s)"
step_started="$started"

log() { echo "[restore $(date -u +%H:%M:%S)] $*"; }
fail() { echo "[restore $(date -u +%H:%M:%S)] FAILED: $*" >&2; exit 1; }
step() { now="$(date +%s)"; log "$1 ($((now - step_started)) s)"; step_started="$now"; }
s3() { aws --endpoint-url "${BACKUP_S3_ENDPOINT:?}" s3 "$@"; }
decrypt() { age -d -i "$identity"; }
clickhouse() {
  curl -fsS --max-time 60 -u "${CLICKHOUSE_USER:?}:${CLICKHOUSE_PASSWORD:?}" --data-binary "$1" "${CLICKHOUSE_URL:?}/"
}
# The newest key (last field of `aws s3 ls`) whose stamp (YYYY-MM-DDTHHMMSSZ, after the given prefix) is at or before
# the target.
newest() {
  awk -v target="$target" -v prefix="$1" '{ key = $NF; stamp = key; sub(prefix, "", stamp); if (substr(stamp, 1, 18) <= target) print key }' \
    | sort | tail -n 1
}
[ -r "$identity" ] || fail "cannot read $identity"

# --- Choose ---
dump="$(s3 ls "$bucket/postgres/" | newest "^")"
clickhouse_key="$(s3 ls --recursive "$bucket/clickhouse/" | newest "^clickhouse/[^/]*/(full|incr)-")"
journal="$(s3 ls "$bucket/journal/" | sort | tail -n 1 | awk '{ print $NF }')"
[ -n "$dump" ] || fail "no PostgreSQL dump at or before $target"
[ -n "$clickhouse_key" ] || fail "no ClickHouse backup at or before $target"
[ -n "$journal" ] || fail "no deletion journal"
# Backups made before #352 have no retention periods.
retention="$(s3 ls "$bucket/retention/" 2>/dev/null | sort | tail -n 1 | awk '{ print $NF }' || true)"
week="$(echo "$clickhouse_key" | cut -d/ -f2)"
name="$(basename "$clickhouse_key" .tar.age)"
log "PostgreSQL: postgres/$dump"
log "ClickHouse: $clickhouse_key$([ "$name" = "$week" ] || echo " on clickhouse/$week/$week.tar.age")"
log "Deletion journal: journal/$journal"
log "Retention periods: ${retention:+retention/}${retention:-none}"

# --- PostgreSQL: a new, empty database, then the dump ---
s3 cp --only-show-errors "$bucket/postgres/$dump" - | decrypt > "$work/postgres.dump" || fail "download of the dump"
step "PostgreSQL dump downloaded and decrypted"
psql -v ON_ERROR_STOP=1 -q -d postgres -c "DROP DATABASE IF EXISTS \"${PGDATABASE:?}\" WITH (FORCE)" \
  -c "CREATE DATABASE \"$PGDATABASE\""
pg_restore --no-owner --exit-on-error --dbname "$PGDATABASE" "$work/postgres.dump" || fail "pg_restore"
step "PostgreSQL restored"

# --- ClickHouse: the week's full and, for an incremental, the incremental, back on the backups disk ---
for part in $( [ "$name" = "$week" ] && echo "$week" || echo "$week $name" ); do
  rm -rf "${backups:?}/$part"
  s3 cp --only-show-errors "$bucket/clickhouse/$week/$part.tar.age" - | decrypt | tar -C "$backups" --numeric-owner -xf - \
    || fail "download of clickhouse/$week/$part.tar.age"
done
# The next backup run starts a new week with a full backup.
rm -f "$backups/current-full"
step "ClickHouse backup downloaded and decrypted"
clickhouse "DROP DATABASE IF EXISTS ${CLICKHOUSE_DB:?} SYNC" >/dev/null
id="$(clickhouse "RESTORE DATABASE $CLICKHOUSE_DB FROM Disk('backups', '$name') ASYNC" | cut -f1)"
while :; do
  status="$(clickhouse "SELECT status, error FROM system.backups WHERE id = '$id' FORMAT TSV")"
  case "$status" in
    RESTORED*) break ;;
    RESTORING*|"") sleep 2 ;;
    *) fail "ClickHouse restore of $name: $status" ;;
  esac
done
step "ClickHouse restored"

# --- The deletion journal ---
s3 cp --only-show-errors "$bucket/journal/$journal" - | decrypt > "$work/journal.csv" || fail "download of the journal"
# Journals written before data deletions (#337) end at completed_at, and before environment deletions at
# property_value.
columns="id, scope, requested_by, organization_id, site_id, status, requested_at, completed_at"
case "$(head -n 1 "$work/journal.csv")" in
  *deletes_environment*) columns="$columns, environment, from_date, to_date, event_name, property_path, property_value"
    columns="$columns, received_before, deletes_environment" ;;
  *property_value*) columns="$columns, environment, from_date, to_date, event_name, property_path, property_value" ;;
esac
psql -v ON_ERROR_STOP=1 -q <<EOF
CREATE TEMPORARY TABLE journal (id uuid, scope varchar(20), requested_by uuid, organization_id uuid, site_id uuid,
    status varchar(20), requested_at timestamptz, completed_at timestamptz, environment varchar(32), from_date date,
    to_date date, event_name varchar(120), property_path varchar(200), property_value varchar(1024),
    received_before timestamptz, deletes_environment boolean NOT NULL DEFAULT false);
\copy journal ($columns) FROM '$work/journal.csv' WITH (FORMAT csv, HEADER)
\i /usr/local/share/openmetrics/reapply-deletions.sql
EOF
step "Deletion journal re-applied"

# --- The retention periods ---
if [ -n "$retention" ]; then
  s3 cp --only-show-errors "$bucket/retention/$retention" - | decrypt > "$work/retention.csv" \
    || fail "download of the retention periods"
  psql -v ON_ERROR_STOP=1 -q <<EOF
CREATE TEMPORARY TABLE retention (site_id uuid, retention_months smallint);
\copy retention FROM '$work/retention.csv' WITH (FORMAT csv, HEADER)
\i /usr/local/share/openmetrics/reapply-retention.sql
EOF
  step "Retention periods re-applied"
fi

log "Restore finished in $(($(date +%s) - started)) s"
