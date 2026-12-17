-- The daily rollup of events (docs/ARCHITECTURE.md section 8.4): per local date, site, environment and event
-- name, the distinct events and the distinct visitors. The stats queries read closed days from here and the
-- rest from `events`.
--
-- Built by the job `events-daily-rollup` (DailyRollup), never written by ingest: one day at a time from `events`,
-- duplicates removed by event_id and bots left out. A day is built into events_daily_staging and swapped in with
-- REPLACE PARTITION, so readers see the old or the new day, never half of it; the job recomputes the last 7 days
-- on every run. Built days are recorded in PostgreSQL (rollup_progress).
--
-- visitors holds the uniqExact state, not a number: the distinct visitors of a day over all names come from
-- merging the states (uniqExactMerge); summing per-name counts would count a visitor once per name.
--
-- Data lifecycle (section 9): the same retention as `events` (24 months, whole daily partitions dropped);
-- rebuilt from `events`, so deleting a site's events and rebuilding its days removes it here too
-- (deletion lifecycle, section 9.2). Backed up with the database. No IP addresses or user agents.

CREATE TABLE IF NOT EXISTS events_daily
(
    local_date  Date,
    site_id     UUID,
    environment LowCardinality(String),
    name        LowCardinality(String),
    -- Distinct event_ids.
    events      UInt64,
    -- Distinct visitor_ids, as a mergeable state.
    visitors    AggregateFunction(uniqExact, UInt64)
)
ENGINE = MergeTree
PARTITION BY local_date
ORDER BY (site_id, environment, local_date, name)
TTL local_date + INTERVAL 24 MONTH DELETE
SETTINGS ttl_only_drop_parts = 1;

-- Where the job builds a day before swapping it in; empty between runs.
CREATE TABLE IF NOT EXISTS events_daily_staging AS events_daily;
