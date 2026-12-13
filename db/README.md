# db

Flyway migrations, applied by the backend on startup (docs/ARCHITECTURE.md, section 8):

- `postgres/`: PostgreSQL, the transactional data (section 8.1)
- `clickhouse/`: ClickHouse, the analytics data (section 8.2)

The backend packages both folders (`classpath:db/postgres`, `classpath:db/clickhouse`) and migrates PostgreSQL through Spring Boot's Flyway support and ClickHouse through a second Flyway instance (`ClickHouseConfiguration`). ClickHouse support comes from Flyway's community plugin (`flyway-database-clickhouse`).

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
