-- History for the load test's site (tools/load/README.md): {events:UInt64} events spread evenly over the {days:UInt32}
-- days before today, so the dashboard queries read a realistic amount of data. 85 % page views over 200 pages, about
-- three events per visitor and day, half of them with a referrer; country, browser, OS and device from short lists.
-- The same shape as the ordering-key benchmark (tools/benchmark/ordering-key.mjs), for one site.
--
-- clickhouse-client --param_site=<site id> --param_events=3000000 --param_days=30 --queries-file seed.sql
INSERT INTO openmetrics.events (site_id, environment, local_date, timestamp, received_at, event_id, name, visitor_id,
    hostname, pathname, referrer_host, channel, country_code, browser, os, device_type, props_string, is_bot,
    validation_status, ingest_version)
SELECT {site:UUID}, 'production', local_date, timestamp, timestamp + toIntervalMillisecond(cityHash64(number, 11) % 2000),
    generateUUIDv4(number), name,
    cityHash64({site:UUID}, local_date, cityHash64(number, 3) % greatest(1, intDiv({events:UInt64}, {days:UInt32} * 3))),
    'load.example', page, referrer, if(referrer = '', 'direct', 'referral'),
    ['DE', 'FR', 'NL', 'US', 'GB', 'KE', 'UG', 'IN', 'BR', 'PL'][cityHash64(number, 6) % 10 + 1],
    ['Chrome', 'Safari', 'Firefox', 'Edge', 'Samsung Internet'][cityHash64(number, 7) % 5 + 1],
    ['Windows', 'macOS', 'iOS', 'Android', 'Linux'][cityHash64(number, 8) % 5 + 1],
    ['desktop', 'mobile', 'tablet'][cityHash64(number, 9) % 3 + 1],
    if(name = 'pageview', map(), map('plan', ['free', 'pro', 'team'][cityHash64(number, 10) % 3 + 1])),
    cityHash64(number, 12) % 100 < 2, 'unvalidated', 'load-test'
FROM (
    SELECT number,
        today() - 1 - (number % {days:UInt32}) AS local_date,
        toDateTime64(local_date, 3, 'UTC') + toIntervalMillisecond(cityHash64(number, 1) % 86400000) AS timestamp,
        if(cityHash64(number, 2) % 100 < 85, 'pageview', ['signup', 'purchase', 'download'][cityHash64(number, 4) % 3 + 1]) AS name,
        concat('/p/', toString(cityHash64(number, 5) % 200)) AS page,
        if(cityHash64(number, 13) % 2 = 0, '', ['google.com', 'news.ycombinator.com', 'github.com', 'bing.com'][cityHash64(number, 14) % 4 + 1]) AS referrer
    FROM numbers({events:UInt64})
);
