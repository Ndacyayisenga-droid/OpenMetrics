-- The deletion lifecycle (docs/ARCHITECTURE.md section 9.2; ADR 015).
--
-- A deletion request moves through requested -> scheduled -> running -> verifying -> completed,
-- or ends as failed (retried, then escalated to the operator) or cancelled (only before running).
-- It has one task per store, each with its own status. Requests and tasks are the audit record of
-- the deletion: who asked, the scope, each task's result, the verification and the completion.
--
-- No foreign keys to users, organizations or sites: the request outlives the data it deletes.
--
-- Data lifecycle (section 9): kept as the record of completed deletions (they contain IDs, no
-- personal data). A copy of each completed request is written to the deletion journal in
-- append-only object storage, so it can be re-applied after a database restore (section 9.2).

CREATE TABLE deletion_requests (
    id              uuid        PRIMARY KEY DEFAULT uuidv7(),
    scope           varchar(20) NOT NULL CONSTRAINT deletion_requests_scope_check CHECK (scope IN ('account', 'site')),
    -- The user who asked; for an account deletion also the account being deleted.
    requested_by    uuid        NOT NULL,
    -- The organization of a deleted site; null for an account deletion.
    organization_id uuid,
    -- The deleted site; null for an account deletion.
    site_id         uuid,
    status          varchar(20) NOT NULL DEFAULT 'requested' CONSTRAINT deletion_requests_status_check
        CHECK (status IN ('requested', 'scheduled', 'running', 'verifying', 'completed', 'failed', 'cancelled')),
    requested_at    timestamptz NOT NULL DEFAULT now(),
    -- The promised deadline for deletion from live systems: 7 days after requested_at.
    delete_by       timestamptz NOT NULL DEFAULT now() + interval '7 days',
    -- When every task's verification found no remaining rows.
    completed_at    timestamptz,
    cancelled_at    timestamptz,
    updated_at      timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT deletion_requests_scope_target_check CHECK (
        (scope = 'site' AND site_id IS NOT NULL AND organization_id IS NOT NULL)
        OR (scope = 'account' AND site_id IS NULL AND organization_id IS NULL)),
    CONSTRAINT deletion_requests_delete_by_check CHECK (delete_by > requested_at),
    CONSTRAINT deletion_requests_completed_check CHECK ((status = 'completed') = (completed_at IS NOT NULL)),
    CONSTRAINT deletion_requests_cancelled_check CHECK ((status = 'cancelled') = (cancelled_at IS NOT NULL))
);

-- The deletion job picks up open requests.
CREATE INDEX deletion_requests_open_idx ON deletion_requests (requested_at)
    WHERE status IN ('requested', 'scheduled', 'running', 'verifying', 'failed');
CREATE INDEX deletion_requests_requested_by_idx ON deletion_requests (requested_by);
CREATE INDEX deletion_requests_site_id_idx ON deletion_requests (site_id) WHERE site_id IS NOT NULL;

CREATE TRIGGER deletion_requests_set_updated_at BEFORE UPDATE ON deletion_requests
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

-- One task per store and request. New stores (for example Valkey or Redpanda in Phase 6) are
-- added to the store CHECK constraint in the migration that introduces them.
CREATE TABLE deletion_tasks (
    id           uuid        PRIMARY KEY DEFAULT uuidv7(),
    request_id   uuid        NOT NULL REFERENCES deletion_requests (id) ON DELETE RESTRICT,
    store        varchar(30) NOT NULL CONSTRAINT deletion_tasks_store_check
        CHECK (store IN ('postgresql', 'clickhouse', 'query_cache', 'object_storage')),
    status       varchar(20) NOT NULL DEFAULT 'pending' CONSTRAINT deletion_tasks_status_check
        CHECK (status IN ('pending', 'running', 'verifying', 'completed', 'failed')),
    attempts     integer     NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    -- The last failure, for the operator. Never contains personal data.
    last_error   varchar(2000),
    started_at   timestamptz,
    -- When the verification query found no remaining rows in this store.
    verified_at  timestamptz,
    completed_at timestamptz,
    created_at   timestamptz NOT NULL DEFAULT now(),
    updated_at   timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT deletion_tasks_request_store_key UNIQUE (request_id, store),
    CONSTRAINT deletion_tasks_completed_check CHECK (
        (status = 'completed') = (completed_at IS NOT NULL)
        AND (status <> 'completed' OR verified_at IS NOT NULL))
);

CREATE TRIGGER deletion_tasks_set_updated_at BEFORE UPDATE ON deletion_tasks
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();
