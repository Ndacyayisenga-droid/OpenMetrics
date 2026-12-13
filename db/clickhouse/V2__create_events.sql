-- The raw events table (docs/ARCHITECTURE.md sections 8.2, 8.3 and 9.1; ADRs 004, 008, 009, 014).
--
-- One row per accepted event; rejected events are never stored. Written only by the ingest
-- module through EventWriter (asynchronous inserts that wait for the flush, ADR 005).
--
-- Ordering key: the starting hypothesis of section 8.3. The final key is decided by the Phase 1
-- benchmark (ADR 019); changing it means creating a new table and copying the data.
--
-- site_id is a UUID, the same ID as in PostgreSQL and the API (contracts/openapi.yaml `Id`).
--
-- Data lifecycle (section 9):
-- - Retention: 24 months (approved default). The TTL drops whole monthly partitions once every row
--   is older than the retention period (ttl_only_drop_parts); the query layer hides older rows at
--   once, so expired data is invisible even before its part is dropped.
-- - Deletion requests: batched DELETE mutations per site (section 9.2).
-- - Backups: nightly BACKUP to object storage (section 9.4).
-- - No IP addresses or user agents are stored; visitor_id is the daily salted hash (ADR 008).

CREATE TABLE IF NOT EXISTS events
(
    site_id           UUID,
    -- Derived from the tracking key; `production` in Phase 1.
    environment       LowCardinality(String),
    -- Site-local date at receive time; also the salt period.
    local_date        Date,
    -- Event time: the receive time for browsers, the SDK's timestamp (within the accepted window) for servers.
    timestamp         DateTime64(3, 'UTC'),
    -- Used for usage metering and late-event handling.
    received_at       DateTime64(3, 'UTC'),
    event_id          UUID,
    name              LowCardinality(String),
    -- HMAC-SHA256(salt[site_id, local_date], ip || user_agent), truncated to 64 bits.
    visitor_id        UInt64,
    hostname          String,
    -- Query strings removed except allow-listed UTM parameters.
    pathname          String,
    referrer_host     String,
    referrer_path     String,
    channel           LowCardinality(String),
    utm_source        String,
    utm_medium        String,
    utm_campaign      String,
    utm_term          String,
    utm_content       String,
    country_code      LowCardinality(String),
    -- Empty until Phase 2.
    region            LowCardinality(String),
    city              String,
    browser           LowCardinality(String),
    browser_version   LowCardinality(String),
    os                LowCardinality(String),
    os_version        LowCardinality(String),
    device_type       LowCardinality(String),
    -- Typed property maps (ADR 009): each flattened path goes into the map of its type.
    props_string      Map(LowCardinality(String), String),
    -- Integers are exact within +-2^53; the integer/decimal distinction is kept in observed_properties.
    props_number      Map(LowCardinality(String), Float64),
    props_bool        Map(LowCardinality(String), Bool),
    -- Element type recorded in observed_properties.
    props_array       Map(LowCardinality(String), Array(String)),
    -- Paths explicitly sent as null.
    props_null        Array(LowCardinality(String)),
    -- Original currency; never converted at ingestion (section 8.5).
    revenue_amount    Nullable(Decimal(18, 4)),
    -- ISO 4217; empty when the event has no revenue.
    revenue_currency  LowCardinality(String),
    schema_version    Nullable(UInt32),
    validation_status Enum8('unvalidated' = 1, 'valid' = 2, 'warned' = 3),
    -- Stored for transparency; excluded from metrics and usage.
    is_bot            Bool,
    -- Version of the ingest module that wrote the row, for debugging and reprocessing.
    ingest_version    LowCardinality(String)
)
ENGINE = MergeTree
PARTITION BY toYYYYMM(local_date)
ORDER BY (site_id, environment, local_date, name, timestamp)
TTL local_date + INTERVAL 24 MONTH DELETE
SETTINGS ttl_only_drop_parts = 1;
