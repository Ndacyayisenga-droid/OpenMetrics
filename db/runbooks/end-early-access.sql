-- Ends early access ([ADR 022](../../docs/adr/022-plans-limits-and-prices.md), #382): every organization still on
-- the early-access plan moves to Free from today (UTC) on. Organizations that subscribed to a paid plan are no longer
-- on early access and are not touched. Run it once, in one transaction, when the notice given at the start of paid
-- plans has run out (60 days after db/runbooks/start-paid-plans.sql):
--
--   psql "$DATABASE_URL" -1 -f db/runbooks/end-early-access.sql
--
-- The quotas are evaluated against Free at the next metering run (openmetrics.usage.metering-interval), so an
-- organization above Free's allowance gets the soft-limit and grace notices first, as with any plan change.
\set ON_ERROR_STOP on

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM plans WHERE id = 'free' AND is_default) THEN
        RAISE EXCEPTION 'Free is not the default plan: run db/runbooks/start-paid-plans.sql first';
    END IF;
END
$$;

-- An early access that started today is replaced; any other ends today and Free follows.
UPDATE subscriptions SET plan_id = 'free'
WHERE plan_id = 'early_access' AND ends_on IS NULL AND starts_on >= (now() AT TIME ZONE 'UTC')::date;

WITH ended AS (
    UPDATE subscriptions SET ends_on = (now() AT TIME ZONE 'UTC')::date
    WHERE plan_id = 'early_access' AND ends_on IS NULL AND starts_on < (now() AT TIME ZONE 'UTC')::date
    RETURNING organization_id
)
INSERT INTO subscriptions (organization_id, plan_id, starts_on)
SELECT organization_id, 'free', (now() AT TIME ZONE 'UTC')::date FROM ended;

SELECT 'moved to free', count(*) FROM subscriptions
WHERE plan_id = 'free' AND ends_on IS NULL AND starts_on = (now() AT TIME ZONE 'UTC')::date;
