-- Notifications by email and in the app (docs/ARCHITECTURE.md feature C8, section 8.1).
--
-- notifications: one row per user and cause, written by the notifications module for every recipient, also when the
-- user gets the kind by email only (in_app false), so a cause is never sent twice: dedupe_key is unique per user.
-- Shown in the notification centre while in_app is true. Deleted after openmetrics.notifications.retention (90 days).
--
-- notification_settings: a user's channels for a kind; a kind without a row uses the default (email and in the app).
-- Required kinds (billing, the hard event limit) are always sent by both, whatever the row says.
--
-- alert_rules: a site's traffic and goal alerts, checked once a day on the day before (stats module, AlertChecks).
-- last_checked_on: the last local day checked, so a day is checked once.
--
-- Data lifecycle (section 9): notifications and settings go with their user; notifications also with their
-- organization; rules with their site. Notifications hold titles and texts written by Open Metrics, with names of
-- organizations, sites and goals and counts, no visitor data.

CREATE TABLE notifications (
    id              uuid          PRIMARY KEY DEFAULT uuidv7(),
    user_id         uuid          NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    organization_id uuid          REFERENCES organizations (id) ON DELETE CASCADE,
    kind            varchar(40)   NOT NULL,
    title           varchar(200)  NOT NULL,
    body            varchar(2000) NOT NULL,
    link            varchar(500)  CHECK (link LIKE '/%'),
    dedupe_key      varchar(300)  NOT NULL,
    in_app          boolean       NOT NULL,
    created_at      timestamptz   NOT NULL DEFAULT now(),
    read_at         timestamptz,
    CONSTRAINT notifications_once UNIQUE (user_id, dedupe_key)
);

CREATE INDEX notifications_centre_idx ON notifications (user_id, created_at DESC) WHERE in_app;
CREATE INDEX notifications_created_idx ON notifications (created_at);

CREATE TABLE notification_settings (
    user_id uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    kind    varchar(40) NOT NULL,
    email   boolean     NOT NULL,
    in_app  boolean     NOT NULL,
    PRIMARY KEY (user_id, kind)
);

CREATE TABLE alert_rules (
    id              uuid        PRIMARY KEY DEFAULT uuidv7(),
    site_id         uuid        NOT NULL REFERENCES sites (id) ON DELETE CASCADE,
    type            varchar(20) NOT NULL CHECK (type IN ('traffic_spike', 'traffic_drop', 'goal_below')),
    metric          varchar(20) CHECK (metric IN ('visitors', 'pageviews')),
    goal_id         uuid        REFERENCES goals (id) ON DELETE CASCADE,
    threshold       integer     NOT NULL CHECK (threshold BETWEEN 1 AND 1000000),
    last_checked_on date,
    created_by      uuid        REFERENCES users (id) ON DELETE SET NULL,
    created_at      timestamptz NOT NULL DEFAULT now(),
    -- A traffic rule has a metric and no goal; a goal rule a goal and no metric.
    CHECK ((type = 'goal_below') = (goal_id IS NOT NULL) AND (type = 'goal_below') = (metric IS NULL)),
    CHECK (type = 'goal_below' OR threshold <= 1000)
);

CREATE INDEX alert_rules_site_idx ON alert_rules (site_id, created_at);
