-- The Phase 1 activation measures of docs/ARCHITECTURE.md section 14.2, for docs/validation/phase-1.md: one row per
-- measure, over the sites created between :'from' and :'to' (dates, UTC; `to` excluded). Read-only.
--
--   psql "$DATABASE_URL" -v from=2027-01-01 -v to=2027-02-01 -f db/runbooks/activation-measures.sql
--
-- - Activation rate: sites whose production environment had its first accepted event within 24 hours of creation.
-- - Time to first event: from site creation to that first event (median and 90th percentile, activated sites only).
-- - Installation success: sites with stored events on 3 or more UTC days in their first 14 days (only sites at least
--   14 days old count).
-- - Retention: sites with stored events in their 4th and in their 12th week (only sites old enough count).
--
-- Weekly active sites also need dashboard visits, which are not recorded yet (issues.md). Deleted sites are gone
-- from `sites` and are not counted.
\set ON_ERROR_STOP on

WITH cohort AS (
    SELECT s.id, s.created_at, e.first_event_at
    FROM sites s
    JOIN environments e ON e.site_id = s.id AND e.name = 'production'
    WHERE s.created_at >= :'from'::date AND s.created_at < :'to'::date
),
active_days AS (
    SELECT c.id, c.created_at, d.day
    FROM cohort c
    JOIN ingest_daily_counts d ON d.site_id = c.id AND d.environment = 'production' AND d.stored_events > 0
),
measures AS (
    SELECT 1 AS position, 'Sites created' AS measure, count(*)::text AS value, count(*) AS sites FROM cohort
    UNION ALL
    SELECT 2, 'Activation rate (first event within 24 h)',
        coalesce(round(100.0 * count(*) FILTER (WHERE first_event_at < created_at + interval '24 hours')
            / nullif(count(*), 0), 1)::text || ' %', '–'),
        count(*)
    FROM cohort
    UNION ALL
    SELECT 3, 'Time to first event, median',
        coalesce(justify_interval(date_trunc('second', percentile_cont(0.5) WITHIN GROUP (ORDER BY first_event_at - created_at)))::text, '–'),
        count(*)
    FROM cohort WHERE first_event_at IS NOT NULL
    UNION ALL
    SELECT 4, 'Time to first event, 90th percentile',
        coalesce(justify_interval(date_trunc('second', percentile_cont(0.9) WITHIN GROUP (ORDER BY first_event_at - created_at)))::text, '–'),
        count(*)
    FROM cohort WHERE first_event_at IS NOT NULL
    UNION ALL
    SELECT 5, 'Installation success (events on 3+ days in the first 14)',
        coalesce(round(100.0 * count(*) FILTER (WHERE days >= 3) / nullif(count(*), 0), 1)::text || ' %', '–'),
        count(*)
    FROM (
        SELECT c.id, count(a.day) FILTER (WHERE a.day < (c.created_at AT TIME ZONE 'UTC')::date + 14) AS days
        FROM cohort c LEFT JOIN active_days a ON a.id = c.id
        WHERE c.created_at <= now() - interval '14 days'
        GROUP BY c.id
    ) installed
    UNION ALL
    SELECT 5 + weeks / 4, format('Retention: events in week %s', weeks),
        coalesce(round(100.0 * count(*) FILTER (WHERE active) / nullif(count(*), 0), 1)::text || ' %', '–'),
        count(*)
    FROM (
        SELECT w.weeks, c.id, bool_or(a.day >= (c.created_at AT TIME ZONE 'UTC')::date + 7 * (w.weeks - 1)
                AND a.day < (c.created_at AT TIME ZONE 'UTC')::date + 7 * w.weeks) IS TRUE AS active
        FROM (VALUES (4), (12)) w (weeks)
        CROSS JOIN cohort c
        LEFT JOIN active_days a ON a.id = c.id
        WHERE c.created_at <= now() - make_interval(weeks => w.weeks)
        GROUP BY w.weeks, c.id
    ) retained
    GROUP BY weeks
)
SELECT measure AS "Measure", value AS "Value", sites AS "Sites counted"
FROM measures
ORDER BY position;
