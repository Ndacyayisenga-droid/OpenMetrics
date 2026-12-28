#!/bin/sh
# Re-applies the newest deletion journal and retention periods in object storage to the restored PostgreSQL database
# (docs/backups.md, "Restore"), so that deletions made and retention periods lowered after the restored point are
# carried out again. Run by restore.sh and pitr.sh after PostgreSQL is restored; psql connects with the PG* settings.
#
#   reapply.sh
#
# Settings: those of restore.sh (BACKUP_AGE_IDENTITY, BACKUP_S3_BUCKET, BACKUP_S3_ENDPOINT, the AWS_* keys) and PGHOST,
# PGUSER, PGPASSWORD, PGDATABASE.
set -eu
# BusyBox ash, the image's shell, has pipefail.
# shellcheck disable=SC3040
set -o pipefail

bucket="s3://${BACKUP_S3_BUCKET:?}"
identity="${BACKUP_AGE_IDENTITY:?the file with the age private key}"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
step_started="$(date +%s)"

log() { echo "[reapply $(date -u +%H:%M:%S)] $*"; }
fail() { echo "[reapply $(date -u +%H:%M:%S)] FAILED: $*" >&2; exit 1; }
step() { now="$(date +%s)"; log "$1 ($((now - step_started)) s)"; step_started="$now"; }
s3() { aws --endpoint-url "${BACKUP_S3_ENDPOINT:?}" s3 "$@"; }
decrypt() { age -d -i "$identity"; }

journal="$(s3 ls "$bucket/journal/" | sort | tail -n 1 | awk '{ print $NF }')"
[ -n "$journal" ] || fail "no deletion journal"
# Backups made before #352 have no retention periods.
retention="$(s3 ls "$bucket/retention/" 2>/dev/null | sort | tail -n 1 | awk '{ print $NF }' || true)"
log "Deletion journal: journal/$journal"
log "Retention periods: ${retention:+retention/}${retention:-none}"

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

