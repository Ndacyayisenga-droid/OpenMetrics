-- The Phase 5 conversion from early access to paid (docs/ARCHITECTURE.md section 14.1, #404), for
-- docs/validation/phase-5.md: one row per measure, over the organizations whose early access started between
-- :'from' and :'to' (dates, UTC; `to` excluded). Read-only.
--
--   psql "$DATABASE_URL" -v from=2027-01-01 -v to=2027-04-01 -f db/runbooks/conversion-measures.sql
--
-- - Started checkout: the organization has a Stripe customer (an owner opened checkout at least once).
-- - Started a trial: Stripe has reported a trial for it.
-- - Paying now: its Stripe subscription is `active` or `past_due`, which is what Stripe charges. A trial is not paid.
-- - Conversion rate: paying now, of the cohort.
-- - Moved to another plan: the organization's early access ended and another plan followed (paid or not).
-- - Time to another plan: from the first day of early access to the first day of the next plan (median).
-- - Cancelled: the Stripe subscription was cancelled (after a trial or after paying).
--
-- Deleted organizations are gone and are not counted.
\set ON_ERROR_STOP on

WITH cohort AS (
    SELECT s.organization_id, min(s.starts_on) AS early_access_on
    FROM subscriptions s
    WHERE s.plan_id = 'early_access'
    GROUP BY s.organization_id
    HAVING min(s.starts_on) >= :'from'::date AND min(s.starts_on) < :'to'::date
),
facts AS (
    SELECT c.organization_id,
        c.early_access_on,
        bc.organization_id IS NOT NULL AS checkout,
        coalesce(bc.trial_used, false) OR bs.trial_ends_at IS NOT NULL AS trial,
        coalesce(bs.status IN ('active', 'past_due'), false) AS paying,
        coalesce(bs.status = 'canceled', false) AS cancelled,
        (SELECT min(n.starts_on) FROM subscriptions n
            WHERE n.organization_id = c.organization_id AND n.plan_id <> 'early_access'
                AND n.starts_on >= c.early_access_on) AS next_plan_on
    FROM cohort c
    LEFT JOIN billing_customers bc ON bc.organization_id = c.organization_id
    LEFT JOIN billing_subscriptions bs ON bs.organization_id = c.organization_id
),
measures AS (
    SELECT 1 AS position, 'Organizations that started early access' AS measure, count(*)::text AS value,
        count(*) AS organizations
    FROM facts
    UNION ALL
    SELECT 2, 'Started checkout', count(*) FILTER (WHERE checkout)::text, count(*) FROM facts
    UNION ALL
    SELECT 3, 'Started a trial', count(*) FILTER (WHERE trial)::text, count(*) FROM facts
    UNION ALL
    SELECT 4, 'Paying now', count(*) FILTER (WHERE paying)::text, count(*) FROM facts
    UNION ALL
    SELECT 5, 'Conversion rate (paying now)',
        coalesce(round(100.0 * count(*) FILTER (WHERE paying) / nullif(count(*), 0), 1)::text || ' %', '–'),
        count(*)
    FROM facts
    UNION ALL
    SELECT 6, 'Moved to another plan', count(*) FILTER (WHERE next_plan_on IS NOT NULL)::text, count(*) FROM facts
    UNION ALL
    SELECT 7, 'Time to another plan, median (days)',
        coalesce((percentile_cont(0.5) WITHIN GROUP (ORDER BY next_plan_on - early_access_on))::text, '–'),
        count(*)
    FROM facts WHERE next_plan_on IS NOT NULL
    UNION ALL
    SELECT 8, 'Cancelled', count(*) FILTER (WHERE cancelled)::text, count(*) FROM facts
)
SELECT measure AS "Measure", value AS "Value", organizations AS "Organizations counted"
FROM measures
ORDER BY position;
