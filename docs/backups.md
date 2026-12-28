# Backups and restore (Phase 1)

Production backs up PostgreSQL and ClickHouse every night to S3-compatible object storage in another location (issue #77; [ARCHITECTURE.md section 9.4](ARCHITECTURE.md#94-backups)). This page explains how it works, how to set it up, and how to restore. Run the restore drill at least once a quarter and record its time below.

## How it works

The `backup` service of [`deploy/docker-compose.prod.yml`](../deploy/docker-compose.prod.yml) is built on the server from [`deploy/backup`](../deploy/backup). It runs [`backup.sh`](../deploy/backup/backup.sh) every night at 02:30 UTC (`BACKUP_SCHEDULE`).

| What | Object | How |
| --- | --- | --- |
| PostgreSQL | `postgres/<stamp>.dump.age` | `pg_dump` of the whole database, custom format, every night |
| | `base/<stamp>_<wal>.tar.gz.age` | `pg_basebackup` of the server, every night, for point-in-time recovery. `<wal>` is the WAL file it starts at or after |
| | `wal/<file>.gz.age` | PostgreSQL's WAL, uploaded every minute ([`wal.sh`](../deploy/backup/wal.sh)): every finished WAL file, and one at least every minute while there are writes |
| ClickHouse | `clickhouse/full-<stamp>/full-<stamp>.tar.age` | `BACKUP DATABASE` in full, on Sundays (`BACKUP_FULL_WEEKDAY`) or when the server has no full backup yet |
| | `clickhouse/full-<stamp>/incr-<stamp>.tar.age` | `BACKUP DATABASE` incremental against that week's full, on the other nights |
| Deletion journal | `journal/<stamp>.csv.age` | Every deletion request that was not cancelled, every night |
| Retention periods | `retention/<stamp>.csv.age` | Every site's retention period, every night |

`<stamp>` is the UTC start time of the run, for example `2026-12-24T023000Z`.

- **Encryption:** everything is encrypted with [age](https://age-encryption.org) to the public key `BACKUP_AGE_RECIPIENT` before it leaves the server. The private key is not on the server. A copy of the bucket alone, or the server with its storage credentials, cannot read the backups.
- **Separate credentials:** the storage access key belongs to the backup job only. It can list, read, write and delete in the backup bucket and nothing else. The databases and the application never see it.
- **No internet for the databases:** ClickHouse writes its backups to a local disk, the `clickhouse-backups` volume ([`deploy/clickhouse/backups.xml`](../deploy/clickhouse/backups.xml)). The backup job reads them there, encrypts and uploads them. Only the backup job has a network to the internet (`openmetrics-backup`). The week's full backup stays on the volume, because the incrementals refer to it, and an incremental is removed once uploaded.
- **Retention:** each run deletes dumps, base backups, journals and retention periods older than 30 days (`BACKUP_RETENTION_DAYS`), and the WAL older than the oldest base backup left. A week's ClickHouse backups are deleted together once the newest of them may be older than 30 days, that is when the full is more than 37 days old. So every night of the last 30 days can be restored.
- **Point-in-time recovery:** PostgreSQL copies each WAL file to the `postgres-wal` volume when it is full, and at least every minute while there are writes (`archive_mode`, `archive_timeout=60` and `hba_file` in [`docker-compose.prod.yml`](../deploy/docker-compose.prod.yml); [`deploy/postgres/pg_hba.conf`](../deploy/postgres/pg_hba.conf) allows the backup job's replication connection). The backup job's `wal.sh` runs every minute: it compresses, encrypts and uploads each file and removes it. With `wal_recycle=off`, the unused rest of a WAL file is zeros, so a file closed after a minute compresses to almost nothing. If the uploads fail, the files wait on the volume and are retried. Above `BACKUP_WAL_MAX_MB` (4096) the oldest are dropped so that the disk cannot fill, and the log says that point-in-time recovery has a gap until the next base backup.
- **What can be lost:** for PostgreSQL (accounts, sites, settings, billing), about two minutes: the WAL not yet closed and uploaded. For ClickHouse (the events), up to a day: everything after the last backup. That is the promise on [`/docs/guarantees`](../apps/web/src/app/(docs)/docs/guarantees/page.tsx).
- **Deleted data in backups:** data deleted in the live databases stays in the backups until they expire, within 30 days. The backups are never edited. A restore brings it back, and the journal deletes it again (below). The same goes for data hidden by a lowered retention period: the restore sets the period again.

## Setting it up

The owner does this once, before production holds customer data:

1. **Bucket:** at an S3-compatible provider, create a bucket in another location than the server, for example another data centre region of an EU provider. Turn versioning off; the backup job deletes old backups itself. If the provider offers object lock, leave it off for this bucket: retention deletes objects.
2. **Access key:** create one that can only use this bucket.
3. **age key pair:** on a computer that is not the server, run `age-keygen -o openmetrics-backup.key`. Keep the file in the password manager and in a second safe place: without it no backup can be restored. The line `# public key: age1…` is `BACKUP_AGE_RECIPIENT`.
4. **Settings:** in `/etc/openmetrics/prod.env` (see [`deploy/prod.env.example`](../deploy/prod.env.example)), set `BACKUP_S3_ENDPOINT`, `BACKUP_S3_BUCKET`, `BACKUP_S3_REGION`, `BACKUP_S3_ACCESS_KEY_ID`, `BACKUP_S3_SECRET_ACCESS_KEY` and `BACKUP_AGE_RECIPIENT`.
5. **Start it:** deploy as usual, or start the service on its own: `docker compose -f docker-compose.prod.yml --env-file /etc/openmetrics/prod.env up -d --build backup`. If ClickHouse was already running before `deploy/clickhouse/backups.xml` existed, recreate it once so it gets the disk: `... up -d --force-recreate clickhouse`. This stops ClickHouse for a few seconds; ingest answers `503` meanwhile and browsers retry.
6. **First backup:** run it now instead of waiting for the night: `docker compose ... run --rm backup backup.sh`. The log lists every uploaded object.

To see the last runs: `docker compose ... logs backup`. The file `last-success` on the `clickhouse-backups` volume holds the time of the last successful run. Until monitoring alerts on it (#78, issues.md entry 37), check the log after deploys.

## Restore

[`restore.sh`](../deploy/backup/restore.sh) restores both databases from the newest backups at or before a date or stamp. Then it re-applies the newest deletion journal and the newest retention periods. Each step prints its duration.

1. **Stop the application:** stop the web app and the backend of the active color (`docker compose -p openmetrics-prod-<color> -f docker-compose.prod-app.yml --env-file /etc/openmetrics/prod.env stop`). Caddy answers `502` meanwhile, so events sent during the restore are lost.
2. **The private key:** copy it to the server, readable by root only, for example `/root/openmetrics-backup.key`. Remove it after the restore.
3. **Restore:**
   ```bash
   docker compose -f docker-compose.prod.yml --env-file /etc/openmetrics/prod.env run --rm \
     -v /root/openmetrics-backup.key:/run/age.key:ro -e BACKUP_AGE_IDENTITY=/run/age.key \
     backup restore.sh 2026-12-24
   ```
   Leave out the date for the newest backups. On a new server, first create the settings file and start PostgreSQL and ClickHouse (`up -d --wait postgres clickhouse`).
4. **What happens:**
   - PostgreSQL is dropped and recreated, then the dump is restored into it.
   - ClickHouse's database is dropped. The week's full backup and the incremental, if any, are downloaded to the backups disk, and ClickHouse restores from them.
   - The deletion journal is re-applied ([`reapply-deletions.sql`](../deploy/backup/reapply-deletions.sql)): every deletion request the restored database does not have is recorded again with its original ID and time, with the same effects as when it was made. A site is hidden at once, an account is blocked, a deleted environment is removed again with its tracking keys, and a data deletion (part of a site's data, with its criteria) gets its hiding job again. Journals written before data deletions existed are read too. The deletion scheduler and executor then carry it out again, and the audit log records `deletion_request.reapplied`.
   - The retention periods are re-applied ([`reapply-retention.sql`](../deploy/backup/reapply-retention.sql)): every site whose restored period differs from the newest one gets it again, so the stats queries hide data older than a period lowered after the backup at once. A retention run is enqueued to delete that data again, and the audit log records `site.retention_reapplied`. Backups made before retention periods were backed up (#352) skip this step.
   - The next backup run starts a new week with a full backup.
5. **Start the application:** run `deploy.sh` with the running version's commit SHA. The backend applies any migration newer than the backup.
6. **Check:** check the dashboard of a site you know. Then check that the re-applied deletions finish: `SELECT status, count(*) FROM deletion_requests GROUP BY status`.

Deletions requested after the newest journal (at most a day) are not in it. The audit log of the lost day is lost too, so ask support to repeat any deletion confirmed in that time. issues.md entry 23 tracks writing the journal at each completion instead.

## Point-in-time recovery

[`pitr.sh`](../deploy/backup/pitr.sh) recovers PostgreSQL to a chosen second, for example just before a bad migration or a mistaken bulk change. ClickHouse is not touched; restore it with `restore.sh` if it is lost too.

1. **Choose the moment** in UTC, for example from the audit log or the deploy log: the last second whose state you want back.
2. **Stop the application and PostgreSQL:** stop the active color's web app and backend (step 1 of the restore), then `docker compose -f docker-compose.prod.yml --env-file /etc/openmetrics/prod.env stop postgres`. Zitadel uses another database server and keeps running.
3. **The private key:** as in the restore.
4. **Recover:**
   ```bash
   docker compose -f docker-compose.prod.yml --env-file /etc/openmetrics/prod.env run --rm --no-deps \
     -v /root/openmetrics-backup.key:/run/age.key:ro -e BACKUP_AGE_IDENTITY=/run/age.key \
     -v openmetrics-prod_postgres-data:/var/lib/postgresql \
     backup pitr.sh '2026-12-28 14:05:00'
   ```
5. **What happens:**
   - The newest base backup that started before the moment is downloaded and unpacked in place of the data directory. The current one is kept beside it as `18/before-pitr-<stamp>` on the volume.
   - The WAL from that base backup on is downloaded. A PostgreSQL server in the job's container replays it up to the moment and promotes, starting a new timeline. A moment after the newest uploaded WAL fails, because PostgreSQL does not end recovery early.
   - The deletion journal and the retention periods are re-applied, as in the restore.
   - Each step prints its duration.
6. **Start PostgreSQL and the application:** `up -d postgres`, then `deploy.sh` with the running version's commit SHA.
7. **Take a base backup** on the new timeline: `docker compose ... run --rm backup backup.sh`.
8. **Check**, as after a restore. Then delete the kept data directory: `docker compose ... run --rm --no-deps -v openmetrics-prod_postgres-data:/var/lib/postgresql --entrypoint sh backup -c 'rm -rf /var/lib/postgresql/18/before-pitr-*'`.

The first time, recreate PostgreSQL so that it archives its WAL (`up -d --force-recreate postgres`; deploy.sh does not restart the databases). This stops it for a few seconds.

## Restore drill

| Date | Where | Data | Restore time | By |
| --- | --- | --- | --- | --- |
| 2026-12-24 | CI (`deploy/test-backup.sh`, GitHub runner, 4 vCPUs) | 1,000,000 events in two sites, all migrations | full: 7 s; full + incremental with the journal: 8 s (each about 3 s download and decryption, 1 s PostgreSQL, 2 s ClickHouse) | Automated test of #77 |
| 2026-12-28 | Locally (`deploy/test-backup.sh`, Docker Desktop on an Apple silicon laptop) | As on 2026-12-27, plus point-in-time recovery of PostgreSQL to a chosen second | full: 9 s; full + incremental with the journal and the retention periods: 10 s; point-in-time recovery: 13 s (5 s base backup, 4 s for 5 WAL files, 1 s replay, 3 s journal and retention periods) | Automated test of #399 |
| 2026-12-27 | Locally (`deploy/test-backup.sh`, Docker Desktop on an Apple silicon laptop) | 1,000,000 events in two sites, all migrations; after the backups a site deletion, two granular deletions (an event property, an environment) and a lowered retention period | full: 9 s; full + incremental with the journal and the retention periods: 10 s (about 4 s download and decryption, 1 s PostgreSQL, 1 s ClickHouse download, 2 s ClickHouse, 2 s journal, under 1 s retention periods) | Automated test of #352 |

The CI test runs on every change to the backups:
1. It backs up three times: full, incremental, then incremental after a site deletion, two granular deletions (an event property, an environment) and a lowered retention period.
2. It checks the encryption and the retention.
3. It writes a row before and one after a chosen second, stops PostgreSQL and recovers it to that second with `pitr.sh`. Then it checks that only the first row is there, that the recovery settings are gone, that the old data directory is kept and that the new timeline's history reaches object storage.
4. It removes the databases and their volumes, as on a new server.
5. It restores the full backup, then the incremental one, and checks every count, the re-applied deletions and the re-applied retention period with its retention run.

The first drill on production follows once production holds data (issues.md entry 38). Record each drill in the table, with the restore time from the script's output.
