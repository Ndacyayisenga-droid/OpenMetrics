-- The usage ledger (docs/ARCHITECTURE.md section 11.2; ADR 016): the only basis for billing.
--
-- `metered` rows: written once by the daily metering job per closed UTC day, site and environment;
-- counts are distinct event_ids by received_at. `adjustment` rows: explicit corrections with a
-- reason, possibly negative. Rows are never updated or deleted (enforced by a trigger); the
-- usage for a day is the sum of its rows.
--
-- No foreign keys to organizations or sites: the ledger is kept when they are deleted, because it
-- holds aggregated counts without personal data and is needed for invoices and the legal
-- retention of billing records (section 9.2). site_id and organization_id are plain references.
--
-- Data lifecycle (section 9): kept on site and account deletion; removal after the legal
-- retention period of billing records needs its own migration and job (Phase 5). Backed up with
-- the rest of the database.

CREATE TABLE usage_daily (
    id               uuid         PRIMARY KEY DEFAULT uuidv7(),
    organization_id  uuid         NOT NULL,
    site_id          uuid         NOT NULL,
    environment      varchar(32)  NOT NULL CHECK (environment ~ '^[a-z][a-z0-9_-]{0,31}$'),
    -- UTC day.
    day              date         NOT NULL,
    kind             varchar(20)  NOT NULL CONSTRAINT usage_daily_kind_check CHECK (kind IN ('metered', 'adjustment')),
    -- Accepted events, excluding bots and duplicates (contract: billable_events).
    billable_events  bigint       NOT NULL,
    duplicate_events bigint       NOT NULL,
    rejected_events  bigint       NOT NULL,
    -- The metering job run that wrote a metered row.
    job_run_id       uuid,
    -- Why an adjustment was made.
    reason           varchar(500),
    created_at       timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT usage_daily_metered_check CHECK (
        kind <> 'metered'
        OR (billable_events >= 0 AND duplicate_events >= 0 AND rejected_events >= 0
            AND job_run_id IS NOT NULL AND reason IS NULL)),
    CONSTRAINT usage_daily_adjustment_check CHECK (
        kind <> 'adjustment' OR (reason IS NOT NULL AND reason <> ''))
);

-- One metered row per day, site and environment: a re-run of the job cannot count a day twice.
CREATE UNIQUE INDEX usage_daily_one_metered_row_idx
    ON usage_daily (site_id, environment, day) WHERE kind = 'metered';

-- Usage per organization and range (Billing & Usage, quotas).
CREATE INDEX usage_daily_organization_day_idx ON usage_daily (organization_id, day);

CREATE FUNCTION usage_daily_reject_change() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    RAISE EXCEPTION 'usage_daily rows are immutable: add an adjustment row instead'
        USING ERRCODE = 'restrict_violation';
END;
$$;

CREATE TRIGGER usage_daily_immutable BEFORE UPDATE OR DELETE ON usage_daily
    FOR EACH ROW EXECUTE FUNCTION usage_daily_reject_change();
