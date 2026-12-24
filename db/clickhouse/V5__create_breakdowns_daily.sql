-- The daily rollup of the dashboard breakdowns (docs/ARCHITECTURE.md section 8.4): per local date, site,
-- environment, dimension (page, referrer, source, country, device, browser, os and any later one) and value, the
-- distinct visitors and the distinct pageviews. The breakdown queries read built days from here and the other days
-- from `events`, and add the two.
--
-- Built by the job `breakdowns-daily-rollup` (BreakdownRollup), never written by ingest: one closed day at a time
-- from the pageviews in `events`, duplicates removed by event_id and bots left out, with the value expression of
-- each dimension (stats Dimension). A day is built into breakdowns_daily_staging and swapped in with REPLACE
-- PARTITION; the job recomputes the last 7 closed days on every run. Built days are recorded per dimension in
-- PostgreSQL (rollup_progress, rollup 'breakdowns_daily:<dimension>'), so a dimension added later is read from the
-- raw events until its days are built.
--
-- visitors is a plain count: a breakdown's visitors over a range are the distinct (local date, visitor) pairs, so
-- the counts of the days add up.
--
-- Data lifecycle (section 9): the same retention as `events` (24 months, whole daily partitions dropped); deleted
-- with the site (ClickHouseSiteData). Backed up with the database. No IP addresses or user agents.

CREATE TABLE IF NOT EXISTS breakdowns_daily
(
    local_date  Date,
    site_id     UUID,
    environment LowCardinality(String),
    -- The API name of the dimension.
    dimension   LowCardinality(String),
    -- The dimension's value; NULL for none or unknown, as in the breakdown.
    value       Nullable(String),
    -- Distinct visitor_ids of the day.
    visitors    UInt64,
    -- Distinct event_ids named pageview.
    pageviews   UInt64
)
ENGINE = MergeTree
PARTITION BY local_date
ORDER BY (site_id, environment, local_date, dimension)
TTL local_date + INTERVAL 24 MONTH DELETE
SETTINGS ttl_only_drop_parts = 1;

-- Where the job builds a day before swapping it in; empty between runs.
CREATE TABLE IF NOT EXISTS breakdowns_daily_staging AS breakdowns_daily;
