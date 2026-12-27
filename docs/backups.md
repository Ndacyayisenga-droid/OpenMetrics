# Backups and restore (Phase 1)

Production backs up PostgreSQL and ClickHouse every night to S3-compatible object storage in another location (issue #77; [ARCHITECTURE.md section 9.4](ARCHITECTURE.md#94-backups)). This page explains how it works, how to set it up, and how to restore. Run the restore drill at least once a quarter and record its time below.

## How it works

The `backup` service of [`deploy/docker-compose.prod.yml`](../deploy/docker-compose.prod.yml) is built on the server from [`deploy/backup`](../deploy/backup). It runs [`backup.sh`](../deploy/backup/backup.sh) every night at 02:30 UTC (`BACKUP_SCHEDULE`).

| What | Object | How |
| --- | --- | --- |
| PostgreSQL | `postgres/<stamp>.dump.age` | `pg_dump` of the whole database, custom format, every night |
| ClickHouse | `clickhouse/full-<stamp>/full-<stamp>.tar.age` | `BACKUP DATABASE` in full, on Sundays (`BACKUP_FULL_WEEKDAY`) or when the server has no full backup yet |
| | `clickhouse/full-<stamp>/incr-<stamp>.tar.age` | `BACKUP DATABASE` incremental against that week's full, on the other nights |
| Deletion journal | `journal/<stamp>.csv.age` | Every deletion request that was not cancelled, every night |
| Retention periods | `retention/<stamp>.csv.age` | Every site's retention period, every night |

`<stamp>` is the UTC start time of the run, for example `2026-12-24T023000Z`.

- **Encryption:** everything is encrypted with [age](https://age-encryption.org) to the public key `BACKUP_AGE_RECIPIENT` before it leaves the server. The private key is not on the server. A copy of the bucket alone, or the server with its storage credentials, cannot read the backups.
- **Separate credentials:** the storage access key belongs to the backup job only. It can list, read, write and delete in the backup bucket and nothing else. The databases and the application never see it.
- **No internet for the databases:** ClickHouse writes its backups to a local disk, the `clickhouse-backups` volume ([`deploy/clickhouse/backups.xml`](../deploy/clickhouse/backups.xml)). The backup job reads them there, encrypts and uploads them. Only the backup job has a network to the internet (`openmetrics-backup`). The week's full backup stays on the volume, because the incrementals refer to it, and an incremental is removed once uploaded.
- **Retention:** each run deletes dumps, journals and retention periods older than 30 days (`BACKUP_RETENTION_DAYS`). A week's ClickHouse backups are deleted together once the newest of them may be older than 30 days, that is when the full is more than 37 days old. So every night of the last 30 days can be restored.
- **What can be lost:** up to a day of data: everything after the last backup. That is the promise on [`/docs/guarantees`](../apps/web/src/app/(docs)/docs/guarantees/page.tsx).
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

## Restore drill

| Date | Where | Data | Restore time | By |
| --- | --- | --- | --- | --- |
| 2026-12-24 | CI (`deploy/test-backup.sh`, GitHub runner, 4 vCPUs) | 1,000,000 events in two sites, all migrations | full: 7 s; full + incremental with the journal: 8 s (each about 3 s download and decryption, 1 s PostgreSQL, 2 s ClickHouse) | Automated test of #77 |
| 2026-12-27 | Locally (`deploy/test-backup.sh`, Docker Desktop on an Apple silicon laptop) | 1,000,000 events in two sites, all migrations; after the backups a site deletion, two granular deletions (an event property, an environment) and a lowered retention period | full: 9 s; full + incremental with the journal and the retention periods: 10 s (about 4 s download and decryption, 1 s PostgreSQL, 1 s ClickHouse download, 2 s ClickHouse, 2 s journal, under 1 s retention periods) | Automated test of #352 |

The CI test runs on every change to the backups:
1. It backs up three times: full, incremental, then incremental after a site deletion, two granular deletions (an event property, an environment) and a lowered retention period.
2. It checks the encryption and the retention.
3. It removes the databases and their volumes, as on a new server.
4. It restores the full backup, then the incremental one, and checks every count, the re-applied deletions and the re-applied retention period with its retention run.

The first drill on production follows once production holds data (issues.md entry 38). Record each drill in the table, with the restore time from the script's output.
