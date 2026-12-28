-- Billing periods summed from the usage ledger (docs/ARCHITECTURE.md section 11.3; C7). Written by the usage
-- metering job after it meters the closed days: one row per organization with ledger rows in the period.
--
-- A period is a calendar month in UTC. Billable events are summed from `usage_daily` (metered and adjustment rows),
-- separately for the `production` environment and every other one. The allowances are the plan in force on each
-- day, prorated by days; null means no limit (some day of the period was on a plan without one).
--
-- An open period is recomputed on every run. When its last day is metered it is closed and never changes again
-- (enforced by a trigger); a later adjustment to one of its days is in the ledger and the usage API, and billing
-- credits it (#390).
--
-- No foreign key to organizations: like the ledger, closed periods are billing records, kept when the organization
-- is deleted (section 9.2).

CREATE TABLE usage_periods (
    id                       uuid        PRIMARY KEY DEFAULT uuidv7(),
    organization_id          uuid        NOT NULL,
    starts_on                date        NOT NULL,
    -- The last day, included.
    ends_on                  date        NOT NULL,
    -- The last metered day included in the sums.
    complete_through         date        NOT NULL,
    -- The plan in force on complete_through.
    plan_id                  varchar(40) NOT NULL,
    production_events        bigint      NOT NULL,
    non_production_events    bigint      NOT NULL,
    production_allowance     bigint      CHECK (production_allowance >= 0),
    non_production_allowance bigint      CHECK (non_production_allowance >= 0),
    closed_at                timestamptz,
    updated_at               timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT usage_periods_dates_check CHECK (
        ends_on >= starts_on AND complete_through BETWEEN starts_on AND ends_on),
    CONSTRAINT usage_periods_one_per_organization UNIQUE (organization_id, starts_on)
);

CREATE FUNCTION usage_periods_reject_change() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    IF OLD.closed_at IS NOT NULL THEN
        RAISE EXCEPTION 'closed usage periods are immutable'
            USING ERRCODE = 'restrict_violation';
    END IF;
    IF TG_OP = 'DELETE' THEN
        RETURN OLD;
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER usage_periods_closed_immutable BEFORE UPDATE OR DELETE ON usage_periods
    FOR EACH ROW EXECUTE FUNCTION usage_periods_reject_change();
