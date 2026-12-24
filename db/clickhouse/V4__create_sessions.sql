-- Sessions, shown as "visits" (docs/ARCHITECTURE.md sections 6.3 and 8.4): a sequence of events of one visitor_id
-- where no gap exceeds 30 minutes. A session belongs to the local date on which it started (local_date), also when
-- it goes on past midnight (the midnight carry-over keeps its visitor_id).
--
-- Built by the job `sessions-rollup` (SessionRollup), never written by ingest: one start date at a time from
-- `events`, duplicates removed by event_id and bots left out, built into sessions_staging and swapped in with
-- REPLACE PARTITION; the job recomputes the last 7 closed days on every run. Built days are recorded in PostgreSQL
-- (rollup_progress, rollup 'sessions'); other days, such as today, are computed from `events` at query time with the
-- same SQL (SessionsSql).
--
-- Page and source columns describe the session: the entry and exit pages are the pathnames of its first and last
-- pageview (empty without one); hostname, referrer, channel, UTM parameters, country, device, browser and operating
-- system are those of its first event.
--
-- Data lifecycle (section 9): the same retention as `events` (24 months, whole daily partitions dropped); deleted
-- with the site (ClickHouseSiteData). Backed up with the database. No IP addresses or user agents.

CREATE TABLE IF NOT EXISTS sessions
(
    -- The site-local date on which the session started.
    local_date    Date,
    site_id       UUID,
    environment   LowCardinality(String),
    visitor_id    UInt64,
    started_at    DateTime64(3, 'UTC'),
    -- The time of the last event; equal to started_at for a session of one event.
    ended_at      DateTime64(3, 'UTC'),
    -- Distinct event_ids, and those named pageview.
    events        UInt32,
    pageviews     UInt32,
    hostname      String,
    entry_page    String,
    exit_page     String,
    referrer_host String,
    referrer_path String,
    channel       LowCardinality(String),
    utm_source    String,
    utm_medium    String,
    utm_campaign  String,
    utm_term      String,
    utm_content   String,
    country_code  LowCardinality(String),
    browser       LowCardinality(String),
    os            LowCardinality(String),
    device_type   LowCardinality(String)
)
ENGINE = MergeTree
PARTITION BY local_date
ORDER BY (site_id, environment, local_date, started_at, visitor_id)
TTL local_date + INTERVAL 24 MONTH DELETE
SETTINGS ttl_only_drop_parts = 1;

-- Where the job builds a day before swapping it in; empty between runs.
CREATE TABLE IF NOT EXISTS sessions_staging AS sessions;
