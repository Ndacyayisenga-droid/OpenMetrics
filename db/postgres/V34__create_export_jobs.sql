-- Data exports (Phase 4, #344; ARCHITECTURE.md P6): a site's raw events or sessions of a date range, written by
-- ClickHouse as one CSV or Parquet file to object storage (sites/<site id>/exports/<id>.<format>) and downloaded
-- through links that expire. The 'export' job (jobs table) runs it; the file is deleted at expires_at, and with the
-- site (the object_storage store of site deletion). Deleting the site deletes its exports' rows too.
CREATE TABLE export_jobs (
    id              uuid        PRIMARY KEY DEFAULT uuidv7(),
    organization_id uuid        NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    site_id         uuid        NOT NULL REFERENCES sites (id) ON DELETE CASCADE,
    -- Who asked, for the email when it is ready; kept when the account is deleted, without the link to it.
    requested_by    uuid        REFERENCES users (id) ON DELETE SET NULL,
    dataset         text        NOT NULL CHECK (dataset IN ('events', 'sessions')),
    format          text        NOT NULL CHECK (format IN ('csv', 'parquet')),
    -- One environment, or null for all of them.
    environment     text,
    from_date       date        NOT NULL,
    to_date         date        NOT NULL,
    status          text        NOT NULL DEFAULT 'queued'
        CHECK (status IN ('queued', 'running', 'succeeded', 'failed', 'cancelled', 'expired')),
    -- Why it failed: too_large or internal.
    error           text        CHECK (error IN ('too_large', 'internal')),
    rows            bigint      CHECK (rows >= 0),
    size_bytes      bigint      CHECK (size_bytes >= 0),
    requested_at    timestamptz NOT NULL DEFAULT now(),
    finished_at     timestamptz,
    -- When the file is deleted; set when it succeeded.
    expires_at      timestamptz,
    CHECK (from_date <= to_date),
    CHECK ((status = 'failed') = (error IS NOT NULL)),
    CHECK ((status IN ('queued', 'running')) = (finished_at IS NULL)),
    CHECK ((status IN ('succeeded', 'expired')) = (expires_at IS NOT NULL))
);

CREATE INDEX export_jobs_site ON export_jobs (site_id, id DESC);
-- Open exports per organization (the limit of concurrent exports) and expired files (the cleanup).
CREATE INDEX export_jobs_open ON export_jobs (organization_id) WHERE status IN ('queued', 'running');
CREATE INDEX export_jobs_expiring ON export_jobs (expires_at) WHERE status = 'succeeded';
