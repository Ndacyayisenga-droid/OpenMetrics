#!/usr/bin/env sh
# Tests the backups of the production Compose file on this machine (issue #77), with S3Mock standing in for the
# object storage:
# 1. applies the migrations and loads two sites with 1,000,000 events;
# 2. backs up (a full ClickHouse backup), adds 100,000 events and backs up again (an incremental one);
# 3. deletes site B the way the deletion executor does, deletes some of site A's data and one of its environments
#    (granular deletions), lowers site A's retention period, and backs up a third time, which writes the journal and
#    the retention periods with it;
# 4. checks that everything uploaded is age-encrypted and that backups older than the retention are deleted, with the
#    WAL before the oldest base backup;
# 5. writes a row before and one after a chosen second, stops PostgreSQL and recovers it to that second from the base
#    backup and the uploaded WAL (point-in-time recovery), timing it: the first row must be there, the second not;
# 6. removes the databases with their volumes, as on a new server, and restores the full backup, then the
#    incremental one, timing each: the second restore brings site B, site A's deleted data and its old retention
#    period back, and the journal and the retention periods must take them away again.
# Prints the restore and recovery times for docs/backups.md. Needs Docker; builds deploy/backup.
#
# Usage: deploy/test-backup.sh
set -eu

here="$(cd "$(dirname "$0")" && pwd)"
root="$(cd "$here/.." && pwd)"
work="$(mktemp -d)"
project=openmetrics-backup-test
s3_image="adobe/s3mock:5.2.3"

log() { echo "[test $(date -u +%H:%M:%S)] $*"; }
fail() { echo "[test $(date -u +%H:%M:%S)] ✖ $*" >&2; exit 1; }
expect() { [ "$2" = "$3" ] || fail "$1: expected $3, got $2"; log "✔ $1: $2"; }

# pg_dump must match the server: deploy/backup builds on the same PostgreSQL image.
[ "$(sed -n 's/^FROM \(postgres:.*\)$/\1/p' "$here/backup/Dockerfile")" = "$(sed -n 's/^ *image: \(postgres:.*\)$/\1/p' "$here/docker-compose.prod.yml")" ] \
  || fail "deploy/backup/Dockerfile and docker-compose.prod.yml use different PostgreSQL images"
docker compose ls --all --format json | grep -q "\"$project\"" && fail "a Compose project $project exists"

mkdir "$work/caddy"
cp "$here/docker-compose.prod.yml" "$work/"
cp -R "$here/backup" "$here/clickhouse" "$work/"
mkdir "$work/postgres" && cp "$here/postgres/pg_hba.conf" "$work/postgres/"
cat > "$work/s3.yml" <<EOF
services:
  s3:
    image: $s3_image
    networks: [backup]
EOF
cat > "$work/prod.env" <<EOF
DOMAIN=localhost
ACME_EMAIL=ops@example.org
POSTGRES_PASSWORD=$(openssl rand -hex 16)
CLICKHOUSE_PASSWORD=$(openssl rand -hex 16)
BACKUP_S3_ENDPOINT=http://s3:9090
BACKUP_S3_BUCKET=openmetrics-backups
BACKUP_S3_ACCESS_KEY_ID=backup-test
BACKUP_S3_SECRET_ACCESS_KEY=backup-test-secret
EOF

compose() { docker compose -p "$project" -f "$work/docker-compose.prod.yml" -f "$work/s3.yml" --env-file "$work/prod.env" "$@"; }
cleanup() {
  status=$?
  [ "$status" -eq 0 ] || compose logs --no-color --tail 50 clickhouse postgres >&2 || true
  compose down -v --remove-orphans >/dev/null 2>&1 || true
  rm -rf "$work"
  exit "$status"
}
trap cleanup EXIT INT TERM

psql() { compose exec -T postgres psql -U openmetrics -d openmetrics -v ON_ERROR_STOP=1 -qtAX "$@"; }
# shellcheck disable=SC2016 # expanded by the container's shell
# The image has no shell; clickhouse-client reads CLICKHOUSE_USER and CLICKHOUSE_PASSWORD from the environment.
ch() { compose exec -T clickhouse clickhouse-client -d openmetrics --multiquery ; }
chq() { echo "$1" | ch; }
backup() { compose run --rm -T "$@" backup backup.sh | tee "$work/backup.log" >&2; sed -n 's/.*Run \([0-9TZ-]*\)$/\1/p' "$work/backup.log"; }
s3() { compose run --rm -T --no-deps backup aws --endpoint-url http://s3:9090 s3 "$@"; }
# Waits until ClickHouse's entrypoint has created the database, after which the server keeps running.
clickhouse_ready() {
  for _ in $(seq 1 60); do [ "$(chq 'EXISTS DATABASE openmetrics' 2>/dev/null)" = 1 ] && return 0; sleep 1; done
  fail "ClickHouse did not create its database"
}

log "Building the backup image and starting PostgreSQL, ClickHouse and S3Mock"
compose build -q backup
compose up -d --wait postgres clickhouse
compose up -d s3
clickhouse_ready

key="$(compose run --rm -T --no-deps --entrypoint age-keygen backup 2>/dev/null)"
printf '%s\n' "$key" > "$work/age.key"
recipient="$(printf '%s\n' "$key" | sed -n 's/^# public key: //p')"
echo "BACKUP_AGE_RECIPIENT=$recipient" >> "$work/prod.env"
for _ in $(seq 1 30); do s3 mb s3://openmetrics-backups >/dev/null 2>&1 && break; sleep 1; done
s3 ls s3://openmetrics-backups >/dev/null || fail "S3Mock did not start"

log "Applying the migrations and loading the data"
# shellcheck disable=SC2012 # migration names have no spaces; sort -V orders V2 before V10
for file in $(ls "$root"/db/postgres/V*.sql | sort -V); do psql < "$file" >/dev/null; done
# shellcheck disable=SC2012
for file in $(ls "$root"/db/clickhouse/V*.sql | sort -V); do ch < "$file"; done
org=0193b9f0-0000-7000-8000-000000000001
site_a=0193b9f0-0000-7000-8000-00000000000a
site_b=0193b9f0-0000-7000-8000-00000000000b
user=0193b9f0-0000-7000-8000-0000000000aa
psql <<EOF
INSERT INTO users (id, idp_issuer, idp_subject, email) VALUES ('$user', 'https://idp.example', 'u1', 'owner@example.org');
INSERT INTO organizations (id, name) VALUES ('$org', 'Shop');
INSERT INTO memberships (organization_id, user_id, role) VALUES ('$org', '$user', 'owner');
INSERT INTO sites (id, organization_id, name, timezone) VALUES ('$site_a', '$org', 'A', 'UTC'), ('$site_b', '$org', 'B', 'UTC');
INSERT INTO site_hostnames (site_id, organization_id, hostname) VALUES ('$site_a', '$org', 'a.example'), ('$site_b', '$org', 'b.example');
INSERT INTO environments (site_id, name) VALUES ('$site_a', 'production'), ('$site_a', 'staging');
EOF
events() {
  chq "INSERT INTO events (site_id, environment, local_date, timestamp, received_at, event_id, name)
       SELECT '$1', 'production', today(), now64(3), now64(3), generateUUIDv4(), 'pageview' FROM numbers($2)"
}
count() { chq "SELECT count() FROM events WHERE site_id = '$1'"; }
events "$site_a" 600000
events "$site_b" 400000

log "Backup 1 (full)"
first="$(backup -e BACKUP_FORCE=full)"
events "$site_a" 100000
log "Backup 2 (incremental)"
second="$(backup -e BACKUP_FULL_WEEKDAY=0)"
grep -q "clickhouse/full-$first/incr-$second.tar.age" "$work/backup.log" || fail "backup 2 is not an incremental on backup 1"

log "Deleting site B and some of site A's data, and lowering site A's retention period"
psql <<EOF
UPDATE sites SET status = 'deleting' WHERE id = '$site_b';
DELETE FROM site_hostnames WHERE site_id = '$site_b';
INSERT INTO deletion_requests (scope, requested_by, organization_id, site_id, status, completed_at)
VALUES ('site', '$user', '$org', '$site_b', 'completed', now());
INSERT INTO deletion_requests (scope, requested_by, organization_id, site_id, status, completed_at, event_name,
    property_path, property_value)
VALUES ('data', '$user', '$org', '$site_a', 'completed', now(), 'signup', 'email', 'o''brien, "x"@example.com');
DELETE FROM environments WHERE site_id = '$site_a' AND name = 'staging';
UPDATE sites SET retention_months = 1 WHERE id = '$site_a';
INSERT INTO deletion_requests (scope, requested_by, organization_id, site_id, status, completed_at, environment,
    deletes_environment, received_before)
VALUES ('data', '$user', '$org', '$site_a', 'completed', now(), 'staging', true, now() + interval '5 minutes');
EOF
chq "DELETE FROM events WHERE site_id = '$site_b'"

old="$(date -u -d "@$(($(date +%s) - 400 * 86400))" +%Y-%m-%dT%H%M%SZ 2>/dev/null || date -u -r "$(($(date +%s) - 400 * 86400))" +%Y-%m-%dT%H%M%SZ)"
echo stale > "$work/stale"
compose run --rm -T --no-deps -v "$work/stale:/stale:ro" --entrypoint sh backup -c "
  for key in postgres/$old.dump.age journal/$old.csv.age retention/$old.csv.age clickhouse/full-$old/full-$old.tar.age \
      base/${old}_000000010000000000000000.tar.gz.age wal/000000010000000000000000.gz.age; do
    aws --endpoint-url http://s3:9090 s3 cp --only-show-errors /stale s3://openmetrics-backups/\$key
  done"
log "Backup 3 (incremental, with site B's deletion in the journal)"
backup -e BACKUP_FULL_WEEKDAY=0 >/dev/null

log "Checking the uploads"
listing="$(s3 ls --recursive s3://openmetrics-backups/)"
echo "$listing"
expect "PostgreSQL dumps" "$(echo "$listing" | grep -c ' postgres/')" 3
expect "journals" "$(echo "$listing" | grep -c ' journal/')" 3
expect "retention periods" "$(echo "$listing" | grep -c ' retention/')" 3
expect "base backups" "$(echo "$listing" | grep -c ' base/')" 3
[ "$(echo "$listing" | grep -c ' wal/')" -gt 0 ] || fail "no WAL uploaded"
log "✔ WAL: $(echo "$listing" | grep -c ' wal/') file(s)"
expect "WAL before the oldest base backup" "$(echo "$listing" | grep -c ' wal/000000010000000000000000' || true)" 0
expect "ClickHouse backups" "$(echo "$listing" | grep -c " clickhouse/full-$first/")" 3
expect "backups older than the retention" "$(echo "$listing" | grep -c "$old" || true)" 0
for key in $(echo "$listing" | awk '{ print $NF }'); do
  header="$(s3 cp --only-show-errors "s3://openmetrics-backups/$key" - | head -c 21)"
  [ "$header" = "age-encryption.org/v1" ] || fail "$key is not age-encrypted"
done
log "✔ every upload is age-encrypted"

log "Point-in-time recovery"
pitr_before=0193b9f0-0000-7000-8000-0000000000b1
pitr_after=0193b9f0-0000-7000-8000-0000000000b2
psql -c "INSERT INTO organizations (id, name) VALUES ('$pitr_before', 'Before the target')"
sleep 2
# The server's clock, which the commits are stamped with.
target="$(psql -c "SELECT to_char(now() AT TIME ZONE 'UTC', 'YYYY-MM-DD HH24:MI:SS')")"
sleep 2
psql -c "INSERT INTO organizations (id, name) VALUES ('$pitr_after', 'After the target')"
archived="$(psql -c 'SELECT archived_count FROM pg_stat_archiver')"
psql -c 'SELECT pg_switch_wal()' >/dev/null
for _ in $(seq 1 30); do [ "$(psql -c 'SELECT archived_count FROM pg_stat_archiver')" -gt "$archived" ] && break; sleep 1; done
compose run --rm -T --no-deps backup wal.sh >&2
compose stop postgres >/dev/null
compose run --rm -T --no-deps -v "$work/age.key:/run/age.key:ro" -e BACKUP_AGE_IDENTITY=/run/age.key \
  -v "${project}_postgres-data:/var/lib/postgresql" backup pitr.sh "$target" | tee "$work/pitr.log" >&2
pitr_seconds="$(sed -n 's/.*Point-in-time recovery finished in \([0-9]*\) s.*/\1/p' "$work/pitr.log")"
[ -n "$pitr_seconds" ] || fail "point-in-time recovery did not finish"
compose up -d --wait postgres
expect "the row before the target" "$(psql -c "SELECT count(*) FROM organizations WHERE id = '$pitr_before'")" 1
expect "the row after the target" "$(psql -c "SELECT count(*) FROM organizations WHERE id = '$pitr_after'")" 0
expect "the kept data directory" "$(compose run --rm -T --no-deps -v "${project}_postgres-data:/var/lib/postgresql" \
  --entrypoint sh backup -c 'ls -d /var/lib/postgresql/18/before-pitr-* | wc -l' | tr -d ' ')" 1
expect "the recovery settings after recovery" "$(psql -c "SELECT count(*) FROM pg_file_settings
  WHERE name IN ('restore_command', 'recovery_target_time', 'recovery_target_action')")" 0
psql -c 'SELECT pg_switch_wal()' >/dev/null
for _ in $(seq 1 30); do compose exec -T postgres sh -c 'ls /wal' | grep -q '^00000002.history$' && break; sleep 1; done
compose run --rm -T --no-deps backup wal.sh >&2
expect "the new timeline's history in object storage" \
  "$(s3 ls s3://openmetrics-backups/wal/ | grep -c ' 00000002.history.gz.age$' || true)" 1

restore() {
  compose run --rm -T -v "$work/age.key:/run/age.key:ro" -e BACKUP_AGE_IDENTITY=/run/age.key backup restore.sh "$1" \
    | tee "$work/restore.log" >&2
  sed -n 's/.*Restore finished in \([0-9]*\) s$/\1/p' "$work/restore.log"
}
lose_everything() {
  log "Removing the databases and their volumes"
  compose rm -sfv postgres clickhouse >/dev/null
  volumes="${project}_postgres-data ${project}_clickhouse-data ${project}_clickhouse-backups"
  # A one-off `compose run --rm backup` container can still be on its way out (an `s3 cp` cut short
  # by `head` above, for example) and keep a volume in use; remove whatever still holds one.
  # A removal already in progress refuses another one, so retry until each volume is gone.
  for volume in $volumes; do
    attempt=0
    while docker volume inspect "$volume" >/dev/null 2>&1; do
      holders="$(docker ps -aq --filter "volume=$volume")"
      # shellcheck disable=SC2086 # one id per word
      [ -z "$holders" ] || docker rm -f $holders >/dev/null 2>&1 || true
      docker volume rm "$volume" >/dev/null 2>&1 && break
      attempt=$((attempt + 1))
      [ "$attempt" -le 30 ] || fail "the volume $volume is still in use"
      sleep 1
    done
  done
  compose up -d --wait postgres clickhouse
  clickhouse_ready
}

lose_everything
log "Restoring backup 1 (full)"
full_seconds="$(restore "$first")"
expect "events of site A after restoring backup 1" "$(count "$site_a")" 600000
expect "events of site B after restoring backup 1" "$(count "$site_b")" 400000
expect "sites after restoring backup 1" "$(psql -c 'SELECT count(*) FROM sites')" 2

lose_everything
log "Restoring backup 2 (incremental) and re-applying the journal"
incremental_seconds="$(restore "$second")"
expect "events of site A after restoring backup 2" "$(count "$site_a")" 700000
expect "events of site B after restoring backup 2" "$(count "$site_b")" 400000
expect "site B's status" "$(psql -c "SELECT status FROM sites WHERE id = '$site_b'")" deleting
expect "site B's hostnames" "$(psql -c "SELECT count(*) FROM site_hostnames WHERE site_id = '$site_b'")" 0
expect "site A's hostnames" "$(psql -c "SELECT count(*) FROM site_hostnames WHERE site_id = '$site_a'")" 1
expect "site B's deletion request" "$(psql -c "SELECT status FROM deletion_requests WHERE site_id = '$site_b'")" requested
expect "its tasks" "$(psql -c "SELECT string_agg(r.scope || ':' || t.store, ',' ORDER BY r.scope, t.store)
  FROM deletion_tasks t JOIN deletion_requests r ON r.id = t.request_id")" \
  "data:clickhouse,data:clickhouse,data:query_cache,data:query_cache,site:clickhouse,site:postgresql,site:query_cache"
expect "site A's data deletion" "$(psql -c "SELECT concat_ws('|', status, event_name, property_path, property_value)
  FROM deletion_requests WHERE scope = 'data' AND event_name IS NOT NULL")" "requested|signup|email|o'brien, \"x\"@example.com"
expect "site A's environment deletion" "$(psql -c "SELECT concat_ws('|', status, environment, deletes_environment,
  received_before > requested_at) FROM deletion_requests WHERE deletes_environment")" "requested|staging|t|t"
expect "site A's environments" "$(psql -c "SELECT string_agg(name, ',') FROM environments WHERE site_id = '$site_a'")" \
  production
expect "their hiding jobs" "$(psql -c "SELECT count(*) FROM jobs j JOIN deletion_requests r
  ON j.key = 'data-deletion-hide:' || r.id AND j.payload ->> 'request_id' = r.id::text WHERE r.scope = 'data'")" 2
expect "audit records" "$(psql -c "SELECT count(*) FROM audit_log WHERE action = 'deletion_request.reapplied'")" 3
expect "site A's retention period" "$(psql -c "SELECT retention_months FROM sites WHERE id = '$site_a'")" 1
expect "site B's retention period" "$(psql -c "SELECT retention_months FROM sites WHERE id = '$site_b'")" 24
expect "the retention run" "$(psql -c "SELECT count(*) FROM jobs WHERE type = 'retention-enforcement'
  AND status = 'queued' AND key LIKE 'retention-enforcement:restore:%'")" 1
expect "its audit record" "$(psql -c "SELECT concat_ws('|', target_id, details ->> 'from_months', details ->> 'to_months')
  FROM audit_log WHERE action = 'site.retention_reapplied'")" "$site_a|24|1"

log "✔ Backups and restores work. Restore of 1,000,000 events: ${full_seconds} s (full), ${incremental_seconds} s (full + incremental, with the journal); point-in-time recovery of PostgreSQL: ${pitr_seconds} s"
