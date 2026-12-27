-- Deleting an environment (Phase 4, #337; issues.md entry 70): the environment and its tracking keys are removed at
-- once, and a data deletion of the environment deletes its events. Ingest may still accept a cached key for a short
-- while (openmetrics.ingest.key-cache-ttl), so the deletion covers events received up to received_before, a few
-- minutes after the request, instead of up to the request.
ALTER TABLE deletion_requests
    -- The latest receipt of a deleted event; null for up to requested_at.
    ADD COLUMN received_before      timestamptz,
    -- Whether the request also deleted the environment, so a restore removes it again.
    ADD COLUMN deletes_environment  boolean NOT NULL DEFAULT false,
    ADD CONSTRAINT deletion_requests_received_before_check CHECK (
        received_before IS NULL OR (scope = 'data' AND received_before >= requested_at)),
    ADD CONSTRAINT deletion_requests_deletes_environment_check CHECK (
        NOT deletes_environment OR (scope = 'data' AND environment IS NOT NULL));
