-- Scheduled email reports (Phase 4, #350, A18): a standard report (a tab of Reports) or a custom report
-- (report_definitions, V38), sent by email after every past day, week (Monday to Sunday) or calendar month in the
-- site's timezone. ReportScheduling claims due schedules with FOR UPDATE SKIP LOCKED. Deleting the site or the custom
-- report deletes its schedules, and with them their recipients.
CREATE TABLE report_schedules (
    id              uuid        PRIMARY KEY DEFAULT uuidv7(),
    site_id         uuid        NOT NULL REFERENCES sites (id) ON DELETE CASCADE,
    standard_report text        CHECK (standard_report IN ('overview', 'acquisition', 'engagement', 'locations',
                                                           'conversions')),
    report_id       uuid        REFERENCES report_definitions (id) ON DELETE CASCADE,
    frequency       text        NOT NULL CHECK (frequency IN ('daily', 'weekly', 'monthly')),
    next_run_at     timestamptz NOT NULL,
    -- The last day of the last period that was sent, so a period is sent once.
    last_period_end date,
    last_sent_at    timestamptz,
    created_by      uuid        REFERENCES users (id) ON DELETE SET NULL,
    created_at      timestamptz NOT NULL DEFAULT now(),
    updated_at      timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT report_schedules_one_report CHECK ((standard_report IS NULL) <> (report_id IS NULL))
);

CREATE INDEX report_schedules_site ON report_schedules (site_id, id);
CREATE INDEX report_schedules_report ON report_schedules (report_id) WHERE report_id IS NOT NULL;
CREATE INDEX report_schedules_due ON report_schedules (next_run_at);

CREATE TRIGGER report_schedules_set_updated_at
    BEFORE UPDATE ON report_schedules
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

-- Who gets a schedule's emails. A member of the site's organization gets them while still a member (user_id; deleting
-- the account deletes the row). Anyone else first confirms with the link of a confirmation email: only a hash of that
-- link's token is stored. The unsubscribe token goes into every email, so it is stored as it is; it can only stop
-- the emails.
CREATE TABLE report_schedule_recipients (
    id                  uuid         PRIMARY KEY DEFAULT uuidv7(),
    schedule_id         uuid         NOT NULL REFERENCES report_schedules (id) ON DELETE CASCADE,
    email               varchar(254) NOT NULL CHECK (email <> ''),
    user_id             uuid         REFERENCES users (id) ON DELETE CASCADE,
    confirm_token_hash  bytea        UNIQUE,
    confirm_sent_at     timestamptz,
    confirmed_at        timestamptz,
    unsubscribe_token   varchar(64)  NOT NULL UNIQUE,
    unsubscribed_at     timestamptz,
    created_at          timestamptz  NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX report_schedule_recipients_email ON report_schedule_recipients (schedule_id, lower(email));
CREATE INDEX report_schedule_recipients_user ON report_schedule_recipients (user_id) WHERE user_id IS NOT NULL;
