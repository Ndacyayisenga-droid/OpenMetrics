-- Diagnostics of rejected and warned events (docs/ARCHITECTURE.md feature D4, sections 8.4 and 9): one row per
-- event of a tracking request that was rejected, or accepted with a warning, with its reason code from
-- contracts/reason-codes.yaml. Read through the Diagnostics API (diagnostics module).
--
-- Written only by the ingest module (ClickHouseDiagnosticsWriter), with asynchronous inserts that do not wait for
-- the flush: a diagnostic never delays or fails a tracking request, and is readable within about a second.
-- Requests refused as a whole (an unknown key, a wrong origin, a body that is not JSON) are not recorded.
--
-- Data lifecycle (section 9):
-- - Retention: 14 days; the TTL drops whole daily partitions.
-- - Deletion requests: deleted with the site (ClickHouseSiteData).
-- - Backups: with the database.
-- - Only reason metadata and the event as sent, with the query and fragment of url and referrer removed and cut to
--   1,024 characters. No IP addresses or user agents.

CREATE TABLE IF NOT EXISTS ingest_diagnostics
(
    -- Identifies the row for paging; random.
    id          UUID,
    site_id     UUID,
    environment LowCardinality(String),
    received_at DateTime64(3, 'UTC'),
    outcome     Enum8('rejected' = 1, 'warned' = 2),
    -- A reason code with the scope event.
    code        LowCardinality(String),
    -- The event's position in its request.
    event_index UInt8,
    -- As sent, if it was a string; at most 64 characters.
    event_id    Nullable(String),
    -- As sent, if it was a string; at most 120 characters.
    event_name  Nullable(String),
    -- JSON Pointer to the offending member; names fields, never values.
    pointer     Nullable(String),
    detail      Nullable(String),
    payload     String
)
ENGINE = MergeTree
PARTITION BY toDate(received_at)
ORDER BY (site_id, environment, received_at)
TTL toDateTime(received_at) + INTERVAL 14 DAY DELETE
SETTINGS ttl_only_drop_parts = 1;
