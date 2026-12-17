-- What ingest counted per UTC day (by received_at), site and environment (docs/ARCHITECTURE.md section 11.2; ADR 016):
-- the ingest counters the usage ledger takes its rejected events from and reconciliation compares with it.
-- Ingest adds to the counts every few seconds (insert, or add on conflict); the metering job reads them once the day
-- is closed.
--
-- - stored_events: events written to ClickHouse, bots left out.
-- - bot_events: events written to ClickHouse and flagged as bots (stored for transparency, never billed).
-- - retried_events: retries of events stored within ingest's window, acknowledged without being stored again.
-- - rejected_events: events refused with a reason code in a request whose tracking key was valid; requests refused
--   as a whole (bad key, rate limit, body too large) are not counted, because their events were never read.
--
-- No foreign keys, like usage_daily (V5): the counts of a day must outlive a site deleted before the day is metered.
--
-- Data lifecycle (section 9): aggregated counts without personal data, one row per day, site and environment; kept
-- with the ledger they reconcile. Backed up with the rest of the database.

CREATE TABLE ingest_daily_counts (
    site_id         uuid        NOT NULL,
    environment     varchar(32) NOT NULL CHECK (environment ~ '^[a-z][a-z0-9_-]{0,31}$'),
    -- UTC day.
    day             date        NOT NULL,
    organization_id uuid        NOT NULL,
    stored_events   bigint      NOT NULL DEFAULT 0 CHECK (stored_events >= 0),
    bot_events      bigint      NOT NULL DEFAULT 0 CHECK (bot_events >= 0),
    retried_events  bigint      NOT NULL DEFAULT 0 CHECK (retried_events >= 0),
    rejected_events bigint      NOT NULL DEFAULT 0 CHECK (rejected_events >= 0),
    updated_at      timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (site_id, environment, day)
);

CREATE TRIGGER ingest_daily_counts_set_updated_at BEFORE UPDATE ON ingest_daily_counts
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();
