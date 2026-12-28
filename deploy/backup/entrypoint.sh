#!/bin/sh
# Runs backup.sh every night at BACKUP_SCHEDULE (cron syntax, UTC; default 02:30) and wal.sh every minute, with their
# output in the container log. `docker compose run --rm backup backup.sh` or `restore.sh` runs a script once instead.
set -eu

if [ "$#" -gt 0 ]; then exec "$@"; fi

{
  echo "${BACKUP_SCHEDULE:-30 2 * * *} /usr/local/bin/backup.sh > /proc/1/fd/1 2> /proc/1/fd/2"
  # PostgreSQL's archived WAL, for point-in-time recovery.
  echo "* * * * * /usr/local/bin/wal.sh > /proc/1/fd/1 2> /proc/1/fd/2"
} > /etc/crontabs/root
echo "Backups scheduled: ${BACKUP_SCHEDULE:-30 2 * * *} (UTC); WAL every minute"
exec crond -f -l 8
