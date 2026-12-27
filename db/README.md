# db

Flyway migrations, applied by the backend on startup (docs/ARCHITECTURE.md, section 8):

- `postgres/`: PostgreSQL, the transactional data (section 8.1)
- `clickhouse/`: ClickHouse, the analytics data (section 8.2)

The backend packages both folders (`classpath:db/postgres`, `classpath:db/clickhouse`) and migrates PostgreSQL through Spring Boot's Flyway support and ClickHouse through a second Flyway instance (`ClickHouseConfiguration`). ClickHouse support comes from Flyway's community plugin (`flyway-database-clickhouse`).

## PostgreSQL schema

| Table | Contents | Migration |
| --- | --- | --- |
| `users` | Application profile per identity-provider account: unique `idp_issuer` + `idp_subject`, cached `email` and `display_name`, `locale`. No passwords (ADR 010). `disabled_at`: blocked because the account's deletion was requested (V16) | V2 |
| `organizations` | Customer accounts | V2 |
| `memberships` | User's role in an organization: `owner`, `admin` or `viewer` | V2 |
| `sites` | Name, IANA timezone, `status` (`active`, or `deleting` once a deletion request exists), `reporting_currency` for revenue reports (V20, default `EUR`) | V3 |
| `site_hostnames` | Allowed hostnames, lowercase, unique per organization | V3 |
| `environments` | One `production` row per site in Phase 1 | V3 |
| `tracking_keys` | Public keys (`om_pk_...`). Current key: `expires_at` null; previous key during rotation: `expires_at` in the future; at most one current key per environment | V3 |
| `daily_salts` | One random 32-byte salt per site and local date for visitor hashing; deleted after two days (ADR 008) | V4 |
| `usage_daily` | The usage ledger: one `metered` row per UTC day, site and environment, plus `adjustment` rows with a reason. Rows cannot be updated or deleted; no foreign keys, so the ledger outlives deleted sites (ADR 016) | V5 |
| `deletion_requests`, `deletion_tasks` | Deletion lifecycle: request states, 7-day deadline, one task per store with attempts and verification (ADR 015). At most one open account deletion per user (V16) | V6 |
| `audit_log` | Append-only audit records: actor, dotted action, target, JSON details without personal data | V7 |
| `observed_properties` | Property paths and types seen per environment and event name, with first and last seen (ADR 009) | V8 |
| `idempotency_keys` | `Idempotency-Key` per user for Management API writes: a hash of the request and the stored response; expires after 24 hours, deleted with the user | V10 |
| `shedlock` | Locks of the scheduled tasks (ShedLock, ADR 012): one row per task with `lock_until`, so one instance runs a task at a time | V11 |
| `observed_event_names` | Event names seen per environment, with first and last seen; with `observed_properties` the catalogue the per-site limits count | V12 |
| `rollup_progress` | The first and last local date each ClickHouse rollup holds; stats queries read only those days from the rollup | V13 |
| `ingest_daily_counts` | Ingest's counts per UTC day, site and environment: stored, bot, retried and rejected events. The usage ledger takes its rejected events from it, and reconciliation compares its stored events with the ledger (ADR 016). No foreign keys, like `usage_daily` | V15 |
| `saved_segments` | Named filter combinations of a site (Stats API `filter` values, 1 to 5), names unique per site regardless of case; deleted with the site, `created_by` set to null when the user is deleted | V17 |
| `goals` | What counts as a conversion on a site: a page (`path`, `*` for any characters) or a custom event name, counted per visit or per visitor; names unique per site regardless of case; deleted with the site, `created_by` set to null when the user is deleted | V18 |
| `funnels`, `funnel_steps` | Steps a visit goes through in order, 2 to 8 per funnel, each a page (`path`, `*` for any characters) or a custom event name; names unique per site regardless of case; deleted with the site, steps with their funnel, `created_by` set to null when the user is deleted | V19 |
| `report_definitions` | Custom reports of a site: a type (`totals`, `timeseries`, `breakdown`), metrics, a dimension or an interval, Stats API `filter` values, a range rule, an environment, a row limit and a chart, checked by the backend against the allow-lists of the type; names unique per site regardless of case; deleted with the site, `created_by` set to null when the user is deleted | V38 |
| `report_schedules` | Scheduled email reports of a site: a standard report or a custom report, a frequency, the next run and the last period sent (so a period is sent once); deleted with the site or the custom report, `created_by` set to null when the user is deleted | V39 |
| `report_schedule_recipients` | Who gets a schedule's emails: a member (`user_id`, deleted with the account) or an address that confirmed with a link (only the hash of its token is stored), the unsubscribe token and when the address unsubscribed; deleted with the schedule | V39 |
| `shared_links` | Read-only links to a site's dashboard: a name, the shared views, the SHA-256 hash of the link's token, an optional PBKDF2 password hash, an optional expiry and when it was last viewed; revoking deletes the row; deleted with the site, `created_by` set to null when the user is deleted | V40 |
| `annotations` | Notes on one day of a site's charts (a date in the site's timezone, text of 1 to 120 characters), at most 500 per site; deleted with the site, `created_by` set to null when the user is deleted | V21 |
| `api_keys` | Secret API keys of an organization: name, `scopes` (`events:write`, `stats:read`, `schemas:read` from V26), the secret's SHA-256 hash and first 14 characters, the previous hash during a rotation, last use and revocation; deleted with the organization | V25 |

Conventions: UUIDv7 primary keys generated with `uuidv7()` (PostgreSQL 18), `timestamptz` columns, `created_at` on every table and `updated_at` (kept current by the `set_updated_at()` trigger) where rows change. Child rows are removed with their parent (`ON DELETE CASCADE`), so the deletion lifecycle (section 9.2) deletes a site or an organization with one statement. Tables that must outlive the data they describe (`usage_daily`, `ingest_daily_counts`, `deletion_requests`, `audit_log`) hold plain IDs instead of foreign keys. `CoreSchemaIntegrationTests` and `SupportingSchemaIntegrationTests` insert and read every table and check its constraints.

## ClickHouse schema

| Table | Contents | Migration |
| --- | --- | --- |
| `events` | One row per accepted event, with the columns of ARCHITECTURE.md section 8.2: typed property maps, revenue in the original currency, `validation_status`, `is_bot`, `ingest_version`. `PARTITION BY toYYYYMM(local_date)`, `ORDER BY (site_id, environment, local_date, name, timestamp)` (confirmed by the benchmark, ADR 019). Retention: `TTL local_date + INTERVAL 24 MONTH` with `ttl_only_drop_parts`, so whole monthly partitions are dropped; the query layer hides older rows at once | V2 |
| `events_daily`, `events_daily_staging` | The daily rollup: per local date, site, environment and event name, distinct events (`events`) and the `uniqExact` state of distinct visitors (`visitors`), bots left out. Built by the job `events-daily-rollup` into the staging table and swapped in per day (`PARTITION BY local_date`, `REPLACE PARTITION`). Same 24-month TTL as `events` | V3 |
| `fx_rates` | The ECB's euro reference rates: units of each currency per euro, per date. Loaded by the job `fx-rates` (the last 90 days on every run, the whole history when empty); a reloaded rate replaces the earlier one (`ReplacingMergeTree(loaded_at)`). Public data without a TTL, not part of site deletions | V6 |

`site_id` is the UUID from PostgreSQL. `EventsTableIntegrationTests` checks the keys and the TTL, stores and reads an event with every property type, and shows that an expired partition is dropped.

## Writing a migration

- File name: `V<version>__<description>.sql`, for example `V2__create_sites.sql`. Versions are whole numbers, one higher than the last one in the folder; the description uses underscores.
- **Never change a migration that has been merged**: Flyway checks the checksum of every applied migration and refuses to start when one changed. Fix a mistake with a new migration.
- One concern per migration. Keep ClickHouse statements idempotent where ClickHouse allows it (`CREATE TABLE IF NOT EXISTS`): ClickHouse has no transactional DDL, so a migration that fails halfway is not rolled back.
- Every new table is part of retention, deletion and backups (section 9) from its first migration.
- Test it: `./mvnw verify` in `services/backend` runs every migration against PostgreSQL and ClickHouse in Testcontainers (`MigrationsIntegrationTests`), and CI runs the image against the local stack.

## Expand → migrate → contract

Every release must work with the schema of the previous release, and the previous release with the new schema: during a zero-downtime deploy both run at the same time, and self-hosted installations upgrade release by release. A breaking change is therefore split across releases:

1. **Expand** (release N): add the new structure next to the old one, without breaking the old code. New columns are nullable or have a default; new tables are added; nothing is renamed or dropped. The code of release N writes to both the old and the new structure (or the new one is filled by a trigger or a backfill job).
2. **Migrate** (release N, or a job after it): backfill existing data into the new structure. The code of release N+1 reads only the new structure.
3. **Contract** (release N+2 or later, once no running release uses the old structure): drop the old column, table or constraint.

Examples:

| Change | Expand | Migrate | Contract |
| --- | --- | --- | --- |
| Rename a column | Add the new column; write both | Copy old into new; read new | Drop the old column |
| Make a column required | Add it nullable; write it | Backfill; then add `NOT NULL` (PostgreSQL: `NOT VALID` check first, validated separately) | Remove fallbacks for missing values |
| Change a column type | Add a column of the new type; write both | Convert existing rows | Drop the old column |
| Split a table | Create the new table; write both | Copy existing rows | Drop the old columns or table |

Not breaking, so one migration is enough: adding a table, adding a nullable column or one with a default, adding an index (PostgreSQL: `CREATE INDEX CONCURRENTLY` in its own migration, outside a transaction).

Large data changes run as jobs, not migrations, so a deploy does not wait for them.

## Local databases

`docker compose -f deploy/docker-compose.yml up -d --wait` starts PostgreSQL and ClickHouse with the defaults the backend uses (`deploy/README.md`). The backend migrates them on startup; `down -v` deletes them.
