#!/bin/sh
# One backup run (docs/backups.md; docs/ARCHITECTURE.md section 9.4). Everything it uploads is encrypted with age to
# BACKUP_AGE_RECIPIENT, whose private key is not on the server:
#   postgres/<stamp>.dump.age              pg_dump of the whole database (custom format)
#   base/<stamp>_<wal>.tar.gz.age          pg_basebackup of the server, for point-in-time recovery with the WAL that
#                                          wal.sh uploads every minute (pitr.sh); <wal> is the WAL file it starts at or
#                                          after
#   journal/<stamp>.csv.age                the deletion journal: every deletion request that was not cancelled
#   retention/<stamp>.csv.age              every site's retention period, which a restore of an older backup applies
#                                          again, because lowering it hides and then deletes data
#   clickhouse/<full>/<name>.tar.age       ClickHouse BACKUP of the database: a full one (<full> = full-<stamp>) on
#                                          BACKUP_FULL_WEEKDAY (1 = Monday ... 7 = Sunday, default 7) or when there is
#                                          none yet, otherwise an incremental one (incr-<stamp>) against that week's full
# <stamp> is the UTC start time, YYYY-MM-DDTHHMMSSZ, so names sort by time. Then it deletes what is older than
# BACKUP_RETENTION_DAYS (default 30): dumps, base backups, journals and retention periods by their stamp, WAL older
# than the oldest base backup left, and a week's ClickHouse backups once its newest member can be older (the full's
# date before today - retention - 7 days).
#
# ClickHouse writes its backups to the disk `backups` (deploy/clickhouse/backups.xml), the volume this container has
# at /backups. The current week's full stays there, because the incrementals refer to it; an incremental is removed
# once uploaded.
#
# Settings: PGHOST, PGUSER, PGPASSWORD, PGDATABASE; CLICKHOUSE_URL, CLICKHOUSE_USER, CLICKHOUSE_PASSWORD,
# CLICKHOUSE_DB; BACKUP_S3_BUCKET, BACKUP_S3_ENDPOINT, AWS_ACCESS_KEY_ID, AWS_SECRET_ACCESS_KEY, AWS_DEFAULT_REGION;
# BACKUP_AGE_RECIPIENT. BACKUP_FORCE=full forces a full ClickHouse backup.
set -eu
# BusyBox ash, the image's shell, has pipefail.
# shellcheck disable=SC3040
set -o pipefail

stamp="$(date -u +%Y-%m-%dT%H%M%SZ)"
started="$(date +%s)"
bucket="s3://${BACKUP_S3_BUCKET:?}"
retention="${BACKUP_RETENTION_DAYS:-30}"
backups=/backups

log() { echo "[backup $(date -u +%H:%M:%S)] $*"; }
fail() { echo "[backup $(date -u +%H:%M:%S)] FAILED: $*" >&2; exit 1; }
s3() { aws --endpoint-url "${BACKUP_S3_ENDPOINT:?}" s3 "$@"; }
encrypt() { age -r "${BACKUP_AGE_RECIPIENT:?}"; }
clickhouse() {
  curl -fsS --max-time 60 -u "${CLICKHOUSE_USER:?}:${CLICKHOUSE_PASSWORD:?}" --data-binary "$1" "${CLICKHOUSE_URL:?}/"
}

log "Run $stamp"

# --- PostgreSQL ---
pg_dump --format=custom --no-owner | encrypt | s3 cp --only-show-errors - "$bucket/postgres/$stamp.dump.age" \
  || fail "PostgreSQL dump"
log "PostgreSQL: postgres/$stamp.dump.age"

# The base backup needs no WAL of its own (--wal-method=none): point-in-time recovery replays the archived WAL from
# the file current before it started. The server switches to a new WAL file at its end, which wal.sh then uploads.
start_wal="$(psql -v ON_ERROR_STOP=1 -qtAX -c 'SELECT pg_walfile_name(pg_current_wal_lsn())')" \
  || fail "PostgreSQL WAL position"
pg_basebackup --format=tar --pgdata=- --wal-method=none --checkpoint=fast --no-manifest \
  | gzip | encrypt | s3 cp --only-show-errors - "$bucket/base/${stamp}_$start_wal.tar.gz.age" \
  || fail "PostgreSQL base backup"
log "PostgreSQL base backup: base/${stamp}_$start_wal.tar.gz.age"
wal.sh || fail "WAL upload after the base backup"

# The criteria of data deletions come last, so restore.sh also reads journals written before they existed.
journal="SELECT id, scope, requested_by, organization_id, site_id, status, requested_at, completed_at,
  environment, from_date, to_date, event_name, property_path, property_value, received_before, deletes_environment
  FROM deletion_requests WHERE status <> 'cancelled' ORDER BY requested_at"
psql -v ON_ERROR_STOP=1 -q -c "COPY ($journal) TO STDOUT WITH (FORMAT csv, HEADER)" \
  | encrypt | s3 cp --only-show-errors - "$bucket/journal/$stamp.csv.age" || fail "deletion journal"
log "Deletion journal: journal/$stamp.csv.age"
psql -v ON_ERROR_STOP=1 -q -c "COPY (SELECT id AS site_id, retention_months FROM sites ORDER BY id) TO STDOUT WITH (FORMAT csv, HEADER)" \
  | encrypt | s3 cp --only-show-errors - "$bucket/retention/$stamp.csv.age" || fail "retention periods"
log "Retention periods: retention/$stamp.csv.age"

# --- ClickHouse ---
current="$(cat "$backups/current-full" 2>/dev/null || true)"
if [ "${BACKUP_FORCE:-}" = full ] || [ -z "$current" ] || [ ! -d "$backups/$current" ] \
    || [ "$(date -u +%u)" = "${BACKUP_FULL_WEEKDAY:-7}" ]; then
  name="full-$stamp"
  settings=""
  week="$name"
else
  name="incr-$stamp"
  settings=" SETTINGS base_backup = Disk('backups', '$current')"
  week="$current"
fi

id="$(clickhouse "BACKUP DATABASE ${CLICKHOUSE_DB:?} TO Disk('backups', '$name')$settings ASYNC" | cut -f1)"
while :; do
  status="$(clickhouse "SELECT status, error FROM system.backups WHERE id = '$id' FORMAT TSV")"
  case "$status" in
    BACKUP_CREATED*) break ;;
    CREATING_BACKUP*|"") sleep 2 ;;
    *) fail "ClickHouse backup $name: $status" ;;
  esac
done
tar -C "$backups" -cf - "$name" | encrypt | s3 cp --only-show-errors - "$bucket/clickhouse/$week/$name.tar.age" \
  || fail "ClickHouse upload"
log "ClickHouse: clickhouse/$week/$name.tar.age"

if [ "$name" = "$week" ]; then
  echo "$name" > "$backups/current-full"
  # The previous week's full and anything left from failed runs.
  for old in "$backups"/full-* "$backups"/incr-*; do
    if [ -e "$old" ] && [ "$(basename "$old")" != "$name" ]; then rm -rf "$old"; fi
  done
else
  rm -rf "${backups:?}/$name"
fi

# --- Retention ---
day=86400
cutoff="$(date -u -d "@$((started - retention * day))" +%Y-%m-%d)"
week_cutoff="$(date -u -d "@$((started - (retention + 7) * day))" +%Y-%m-%d)"
expired() { awk -v cutoff="$1" -v trim="$2" '{ name = $NF; sub(trim, "", name); if (substr(name, 1, 10) < cutoff) print $NF }'; }

for prefix in postgres base journal retention; do
  s3 ls "$bucket/$prefix/" | expired "$cutoff" "^" | while read -r key; do
    s3 rm --only-show-errors "$bucket/$prefix/$key"
    log "Deleted $prefix/$key (older than $retention days)"
  done
done
# WAL before the oldest base backup left can no longer be replayed. Timeline histories are kept; they are tiny.
oldest_wal="$(s3 ls "$bucket/base/" | awk '{ print $NF }' | sort | head -n 1 | sed -n 's/^[^_]*_\([0-9A-F]\{24\}\)\..*$/\1/p')"
if [ -n "$oldest_wal" ]; then
  expired_wal="$(s3 ls "$bucket/wal/" | awk -v oldest="$oldest_wal" '{ key = $NF; if (key !~ /\.history\./ && substr(key, 1, 24) < oldest) print key }')"
  for key in $expired_wal; do s3 rm --only-show-errors "$bucket/wal/$key"; done
  [ -z "$expired_wal" ] || log "Deleted $(echo "$expired_wal" | wc -l | tr -d ' ') WAL file(s) before $oldest_wal (older than the oldest base backup)"
fi
s3 ls "$bucket/clickhouse/" | awk '$1 == "PRE" { print $2 }' | expired "$week_cutoff" "^full-" | while read -r week_dir; do
  s3 rm --only-show-errors --recursive "$bucket/clickhouse/$week_dir"
  log "Deleted clickhouse/$week_dir (newest backup older than $retention days)"
done

date -u +%Y-%m-%dT%H:%M:%SZ > "$backups/last-success"
log "Done in $(($(date +%s) - started)) s"
