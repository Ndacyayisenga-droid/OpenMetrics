-- Granular deletion requests (Phase 4, #337; docs/ARCHITECTURE.md sections 9.2 and 7.7): the scope 'data' deletes
-- part of a site's data, the events that match every given criterion and were received before the request:
-- an environment, a range of local dates (the site's timezone), an event name, a property value. The data is hidden
-- at once (a job deletes the matching rows with lightweight deletes and rebuilds the affected rollup days), then
-- deleted for good by the daily deletion run, verified and recorded in the deletion journal like a site deletion.
--
-- Data lifecycle (section 9): property_value is what the customer asked to delete, and may be personal data. It is
-- kept while a restore could bring the data back (the backup retention) and cleared afterwards
-- (openmetrics.privacy.deletion-criteria-retention); the other criteria are names and dates and are kept.

ALTER TABLE deletion_requests
    DROP CONSTRAINT deletion_requests_scope_check,
    ADD CONSTRAINT deletion_requests_scope_check CHECK (scope IN ('account', 'site', 'data')),
    DROP CONSTRAINT deletion_requests_scope_target_check,
    ADD CONSTRAINT deletion_requests_scope_target_check CHECK (
        (scope IN ('site', 'data') AND site_id IS NOT NULL AND organization_id IS NOT NULL)
        OR (scope = 'account' AND site_id IS NULL AND organization_id IS NULL)),
    ADD COLUMN environment    varchar(32),
    ADD COLUMN from_date      date,
    ADD COLUMN to_date        date,
    ADD COLUMN event_name     varchar(120),
    ADD COLUMN property_path  varchar(200),
    ADD COLUMN property_value varchar(1024),
    -- The local dates that held matching events when the data was hidden: the rollup days to rebuild.
    ADD COLUMN hidden_days    date[],
    -- When the matching rows were hidden from queries; null until the hiding job has run.
    ADD COLUMN hidden_at      timestamptz,
    ADD CONSTRAINT deletion_requests_criteria_check CHECK (
        (scope = 'data') = (environment IS NOT NULL OR from_date IS NOT NULL OR to_date IS NOT NULL
                            OR event_name IS NOT NULL OR property_path IS NOT NULL)),
    ADD CONSTRAINT deletion_requests_dates_check CHECK (from_date IS NULL OR to_date IS NULL OR from_date <= to_date),
    -- The value is cleared after the backup retention; it never exists without its property.
    ADD CONSTRAINT deletion_requests_property_check CHECK (property_value IS NULL OR property_path IS NOT NULL);
