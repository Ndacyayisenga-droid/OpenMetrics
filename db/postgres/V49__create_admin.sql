-- The Admin API for staff (docs/ARCHITECTURE.md feature C9, sections 10.1 and 15).
--
-- admin_audit: one row per Admin API call, written by the admin module after the response, also for calls it refused
-- (no token, no MFA, a staff role too low). Staff are not users of the product: they are named by the subject and
-- email of the staff identity provider. action, target and reason are what the call did, on what and why (writes
-- require a reason); a refused call has no action. Deleted after openmetrics.admin.audit-retention (400 days).
--
-- plan_overrides: a plan or one limit an organization gets for a while, set by staff, on top of its subscription
-- (plans module, Entitlements). Either plan_id (the organization is on that plan) or feature (that feature's
-- allowance becomes quantity; null for no limit). starts_on is the first UTC day, ends_on the first day after it,
-- as in subscriptions. Revoking ends it today: ends_on becomes today, which leaves an empty range when it began
-- today.
--
-- abuse_flags: staff notes that an organization is suspected of abuse (spam traffic, fraud, illegal use), until
-- resolved. They change nothing by themselves; suspending ingest or an organization is #395.
--
-- Data lifecycle (section 9): overrides and flags go with their organization. Audit rows stay until their retention
-- ends, also after the organization is deleted, so target_id is not a foreign key; they hold staff identities,
-- organization and object IDs and search terms, which may be a customer's email address.

CREATE TABLE admin_audit (
    id            uuid         PRIMARY KEY DEFAULT uuidv7(),
    at            timestamptz  NOT NULL DEFAULT now(),
    staff_subject varchar(255),
    staff_email   varchar(320),
    method        varchar(10)  NOT NULL,
    path          varchar(500) NOT NULL,
    status        smallint     NOT NULL,
    action        varchar(60),
    target_type   varchar(40),
    target_id     varchar(320),
    reason        varchar(500),
    request_id    varchar(100)
);

CREATE INDEX admin_audit_at_idx ON admin_audit (at DESC);
CREATE INDEX admin_audit_target_idx ON admin_audit (target_type, target_id, at DESC);

CREATE TABLE plan_overrides (
    id              uuid         PRIMARY KEY DEFAULT uuidv7(),
    organization_id uuid         NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    plan_id         varchar(40)  REFERENCES plans (id),
    feature         varchar(40)  CHECK (feature ~ '^[a-z][a-z0-9_]{0,39}$'),
    quantity        bigint       CHECK (quantity >= 0),
    starts_on       date         NOT NULL,
    ends_on         date         NOT NULL,
    reason          varchar(500) NOT NULL CHECK (reason <> ''),
    created_by      varchar(320) NOT NULL,
    created_at      timestamptz  NOT NULL DEFAULT now(),
    revoked_by      varchar(320),
    revoked_at      timestamptz,
    CONSTRAINT plan_overrides_kind_check CHECK ((plan_id IS NULL) <> (feature IS NULL)),
    CONSTRAINT plan_overrides_plan_quantity_check CHECK (feature IS NOT NULL OR quantity IS NULL),
    CONSTRAINT plan_overrides_dates_check CHECK (ends_on >= starts_on)
);

CREATE INDEX plan_overrides_organization_idx ON plan_overrides (organization_id, starts_on);

CREATE TABLE abuse_flags (
    id              uuid          PRIMARY KEY DEFAULT uuidv7(),
    organization_id uuid          NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    category        varchar(20)   NOT NULL CHECK (category IN ('spam', 'fraud', 'illegal_content', 'payment', 'other')),
    note            varchar(2000) NOT NULL CHECK (note <> ''),
    created_by      varchar(320)  NOT NULL,
    created_at      timestamptz   NOT NULL DEFAULT now(),
    resolved_by     varchar(320),
    resolved_at     timestamptz,
    resolution      varchar(2000)
);

CREATE INDEX abuse_flags_organization_idx ON abuse_flags (organization_id, created_at DESC);
CREATE INDEX abuse_flags_open_idx ON abuse_flags (organization_id) WHERE resolved_at IS NULL;
