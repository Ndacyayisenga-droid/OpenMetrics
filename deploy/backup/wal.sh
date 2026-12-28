#!/bin/sh
# Uploads PostgreSQL's archived WAL for point-in-time recovery (docs/backups.md). PostgreSQL's archive_command copies
# every finished WAL segment, and one at least every minute while there are writes, to the postgres-wal volume at
# /wal; this script, run every minute, compresses and encrypts each file there to BACKUP_AGE_RECIPIENT, uploads it as
#   wal/<file>.gz.age
# and removes it. A file that fails stays for the next run. If the files waiting exceed BACKUP_WAL_MAX_MB (default
# 4096), the oldest are dropped so that a long outage of the object storage cannot fill the disk: point-in-time
# recovery then has a gap until the next base backup, which the log says.
#
# Settings: BACKUP_S3_BUCKET, BACKUP_S3_ENDPOINT, AWS_ACCESS_KEY_ID, AWS_SECRET_ACCESS_KEY, AWS_DEFAULT_REGION,
# BACKUP_AGE_RECIPIENT, BACKUP_WAL_MAX_MB.
set -eu
# BusyBox ash, the image's shell, has pipefail.
# shellcheck disable=SC3040
set -o pipefail

wal=/wal
log() { echo "[wal $(date -u +%H:%M:%S)] $*"; }
s3() { aws --endpoint-url "${BACKUP_S3_ENDPOINT:?}" s3 "$@"; }

# One run at a time: an upload can take longer than the minute between runs.
exec 9> /tmp/wal.lock
flock -n 9 || exit 0

uploaded=0
failed=""
# Globs sort, and WAL names sort in WAL order; .tmp files are still being written by PostgreSQL.
for path in "$wal"/*; do
  case "$path" in *.tmp) continue ;; esac
  [ -f "$path" ] || continue
  file="$(basename "$path")"
  if [ -n "${BACKUP_S3_BUCKET:-}" ] && [ -n "${BACKUP_AGE_RECIPIENT:-}" ] \
      && gzip -c "$wal/$file" | age -r "$BACKUP_AGE_RECIPIENT" \
        | s3 cp --only-show-errors - "s3://$BACKUP_S3_BUCKET/wal/$file.gz.age"; then
    rm -f "$wal/$file"
    uploaded=$((uploaded + 1))
  else
    failed="$file"
    break
  fi
done
[ "$uploaded" -eq 0 ] || log "Uploaded $uploaded WAL file(s)"

if [ -n "$failed" ]; then
  [ -n "${BACKUP_S3_BUCKET:-}" ] && [ -n "${BACKUP_AGE_RECIPIENT:-}" ] \
    || echo "[wal $(date -u +%H:%M:%S)] FAILED: BACKUP_S3_BUCKET and BACKUP_AGE_RECIPIENT must be set" >&2
  echo "[wal $(date -u +%H:%M:%S)] FAILED: upload of $failed; retrying next minute" >&2
  limit=$((${BACKUP_WAL_MAX_MB:-4096} * 1024))
  while [ "$(du -sk "$wal" | cut -f1)" -gt "$limit" ]; do
    oldest=""
    for path in "$wal"/*; do
      case "$path" in *.tmp) continue ;; esac
      [ -f "$path" ] && { oldest="$(basename "$path")"; break; }
    done
    [ -n "$oldest" ] || break
    rm -f "$wal/$oldest"
    echo "[wal $(date -u +%H:%M:%S)] FAILED: dropped $oldest (over ${BACKUP_WAL_MAX_MB:-4096} MB waiting): point-in-time recovery has a gap until the next base backup" >&2
  done
  exit 1
fi
