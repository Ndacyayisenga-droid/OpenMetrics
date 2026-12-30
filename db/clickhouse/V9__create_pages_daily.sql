-- The daily rollup of the pages of the visits (docs/ARCHITECTURE.md section 8.4): per start date of the visits,
-- site, environment and page, the counts that Reports → Engagement shows (stats/pages). The pages query reads built
-- dates from here and the other dates, such as today, from `events`, and adds the two.
--
-- Built by the job `pages-rollup` (PageRollup), never written by ingest: one start date at a time from the pageviews
-- of the sessions computed from `events` (SessionsSql.pageviews), duplicates removed by event_id and bots left out.
-- A date is built once the day after it has ended everywhere, like `sessions`, into pages_daily_staging and swapped
-- in with REPLACE PARTITION; the job recomputes the last 7 dates on every run. Built dates are recorded in
-- PostgreSQL (rollup_progress, rollup 'pages'). Filtered queries read the raw events.
--
-- Every column is a count or a sum, so the rows of several dates add up: a page's entries over a range are the sum
-- of its entries per date.
--
-- Data lifecycle (section 9): the same retention as `events` (24 months, whole daily partitions dropped); deleted
-- with the site (ClickHouseSiteData). Backed up with the database. No IP addresses or user agents.

CREATE TABLE IF NOT EXISTS pages_daily
(
    -- The site-local date on which the visits started.
    local_date      Date,
    site_id         UUID,
    environment     LowCardinality(String),
    -- The pathname of the pageviews.
    page            String,
    -- Visits whose first pageview was of the page.
    entries         UInt64,
    -- Entries of visits whose only event was that pageview.
    bounces         UInt64,
    -- Visits whose last pageview was of the page.
    exits           UInt64,
    pageviews       UInt64,
    -- Pageviews followed by another pageview of the visit, and the sum of their times to it in milliseconds.
    timed_pageviews UInt64,
    time_ms         Int64,
    -- Visits that viewed the page, those with a scroll_depth event on it, and the sum of their deepest depths.
    page_visits     UInt64,
    scrolled_visits UInt64,
    depth_sum       Float64
)
ENGINE = MergeTree
PARTITION BY local_date
ORDER BY (site_id, environment, local_date, page)
TTL local_date + INTERVAL 24 MONTH DELETE
SETTINGS ttl_only_drop_parts = 1;

-- Where the job builds a date before swapping it in; empty between runs.
CREATE TABLE IF NOT EXISTS pages_daily_staging AS pages_daily;
