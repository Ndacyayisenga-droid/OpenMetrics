-- Data imports (Phase 4, #345; docs/ARCHITECTURE.md P7 and section 8, "import staging tables").
--
-- events.import_id marks the events an import added, with the import's ID (PostgreSQL import_jobs.id); tracked
-- events have the zero UUID. Imported events are ordinary events otherwise: retention (TTL, query hiding,
-- RetentionEnforcement) and deletion requests apply to them alike.
--
-- import_staging holds the rows of a running import, in the events table's columns, until every row of the file
-- is valid: then they are copied into events and the import's partition is dropped. A failed import drops its
-- partition without copying anything.
--
-- Data lifecycle (section 9):
-- - Retention: a partition lives only while its import runs; the import cleanup drops leftovers of imports that
--   ended. Also in RetentionEnforcement's tables.
-- - Deletion requests: deleted with the site (ClickHouseSiteData).
-- - Backups: with the database.

ALTER TABLE events ADD COLUMN IF NOT EXISTS import_id UUID AFTER ingest_version;

CREATE TABLE IF NOT EXISTS import_staging AS events
ENGINE = MergeTree
PARTITION BY import_id
ORDER BY (site_id, environment, local_date, name, timestamp);
