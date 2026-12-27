-- Scheduled exports (Phase 4, #344): each run exports the past period (the previous day, Monday to Sunday or calendar
-- month in the site's timezone) as an ordinary export (export_jobs, V34). ExportScheduling claims due schedules with
-- FOR UPDATE SKIP LOCKED. Deleting the site deletes its schedules.
CREATE TABLE export_schedules (
    id              uuid        PRIMARY KEY DEFAULT uuidv7(),
    organization_id uuid        NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    site_id         uuid        NOT NULL REFERENCES sites (id) ON DELETE CASCADE,
    -- Who created it, and gets the email of each run; kept when the account is deleted, without the link to it.
    created_by      uuid        REFERENCES users (id) ON DELETE SET NULL,
    dataset         text        NOT NULL CHECK (dataset IN ('events', 'sessions')),
    format          text        NOT NULL CHECK (format IN ('csv', 'parquet')),
    environment     text,
    frequency       text        NOT NULL CHECK (frequency IN ('daily', 'weekly', 'monthly')),
    next_run_at     timestamptz NOT NULL,
    last_export_id  uuid,
    created_at      timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX export_schedules_site ON export_schedules (site_id, id);
CREATE INDEX export_schedules_due ON export_schedules (next_run_at);

-- The schedule that created an export; null for exports created through the API.
ALTER TABLE export_jobs ADD COLUMN schedule_id uuid REFERENCES export_schedules (id) ON DELETE SET NULL;
