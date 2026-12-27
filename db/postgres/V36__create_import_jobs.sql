-- Data imports (Phase 4, #345; ARCHITECTURE.md P7 and section 8): a Google Analytics 4 BigQuery export (JSON lines)
-- or a CSV file of the documented format, uploaded to object storage (sites/<site id>/imports/<id>) through a
-- presigned PUT, then read by the 'import' job (jobs table) into the ClickHouse staging table import_staging.
-- Only when every row is valid are the rows added to events, marked with the import's ID; otherwise nothing is.
-- The uploaded file is deleted when the import ends, and with the site (the object_storage store of site
-- deletion). Deleting the site deletes its imports' rows too.
CREATE TABLE import_jobs (
    id                uuid        PRIMARY KEY DEFAULT uuidv7(),
    organization_id   uuid        NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    site_id           uuid        NOT NULL REFERENCES sites (id) ON DELETE CASCADE,
    -- Who created it; kept when the account is deleted, without the link to it.
    requested_by      uuid        REFERENCES users (id) ON DELETE SET NULL,
    source            text        NOT NULL CHECK (source IN ('ga4', 'csv')),
    environment       text        NOT NULL,
    file_name         text        NOT NULL CHECK (length(file_name) BETWEEN 1 AND 255),
    size_bytes        bigint      NOT NULL CHECK (size_bytes > 0),
    status            text        NOT NULL DEFAULT 'awaiting_upload'
        CHECK (status IN ('awaiting_upload', 'queued', 'running', 'succeeded', 'failed', 'cancelled')),
    error             text        CHECK (error IN ('file_missing', 'too_large', 'unreadable', 'too_many_rows',
                                                   'invalid_rows', 'internal')),
    -- A sentence on the error, for people; never file contents beyond a column name.
    error_detail      text,
    rows              bigint      CHECK (rows >= 0),
    imported_rows     bigint      CHECK (imported_rows >= 0),
    -- The first 100 bad rows: [{"row": 17, "field": "timestamp", "message": "..."}]; values from the file are not
    -- repeated, so no personal data is kept.
    row_errors        jsonb       NOT NULL DEFAULT '[]',
    row_error_count   bigint      NOT NULL DEFAULT 0 CHECK (row_error_count >= 0),
    first_date        date,
    last_date         date,
    created_at        timestamptz NOT NULL DEFAULT now(),
    upload_expires_at timestamptz NOT NULL,
    finished_at       timestamptz,
    CHECK ((status = 'failed') = (error IS NOT NULL)),
    CHECK ((status IN ('succeeded', 'failed', 'cancelled')) = (finished_at IS NOT NULL)),
    CHECK ((status = 'succeeded') = (first_date IS NOT NULL AND last_date IS NOT NULL)),
    CHECK (first_date <= last_date)
);

CREATE INDEX import_jobs_site ON import_jobs (site_id, id DESC);
-- Open imports per organization (the limit) and abandoned uploads (the cleanup).
CREATE INDEX import_jobs_open ON import_jobs (organization_id)
    WHERE status IN ('awaiting_upload', 'queued', 'running');
-- The dates earlier imports cover, so that an import never adds a day twice.
CREATE INDEX import_jobs_imported ON import_jobs (site_id, environment) WHERE status = 'succeeded';
