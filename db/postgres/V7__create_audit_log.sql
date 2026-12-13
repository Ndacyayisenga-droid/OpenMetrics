-- Audit records (docs/ARCHITECTURE.md sections 5.3 and 15): who did what to which resource, and
-- when. Written by the `audit` module, append-only: rows are never updated (enforced by a
-- trigger).
--
-- Data lifecycle (section 9): actor and target are IDs, and details must not contain personal
-- data, IP addresses or secrets. Records are removed only by a retention job (retention period
-- decided with the audit module); they are not part of site or account deletion, because they are
-- the evidence that those deletions happened. Backed up with the rest of the database.

CREATE TABLE audit_log (
    id              uuid         PRIMARY KEY DEFAULT uuidv7(),
    occurred_at     timestamptz  NOT NULL DEFAULT now(),
    -- The organization the action belongs to; null for actions outside an organization.
    organization_id uuid,
    actor_type      varchar(20)  NOT NULL CONSTRAINT audit_log_actor_type_check CHECK (actor_type IN ('user', 'system', 'staff')),
    -- The acting user or staff member; null for system actions (scheduled tasks).
    actor_id        uuid,
    -- Dotted, past tense, for example site.created, tracking_key.rotated, member.role_changed.
    action          varchar(100) NOT NULL CHECK (action ~ '^[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*)+$'),
    target_type     varchar(50)  NOT NULL CHECK (target_type ~ '^[a-z][a-z0-9_]*$'),
    target_id       uuid,
    details         jsonb        NOT NULL DEFAULT '{}'::jsonb CHECK (jsonb_typeof(details) = 'object'),
    -- X-Request-Id of the request that caused the action, if any.
    request_id      varchar(64),
    CONSTRAINT audit_log_actor_check CHECK ((actor_type = 'system') = (actor_id IS NULL))
);

CREATE INDEX audit_log_organization_occurred_at_idx ON audit_log (organization_id, occurred_at DESC);
CREATE INDEX audit_log_target_idx ON audit_log (target_type, target_id);

CREATE FUNCTION audit_log_reject_update() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    RAISE EXCEPTION 'audit_log rows are append-only'
        USING ERRCODE = 'restrict_violation';
END;
$$;

CREATE TRIGGER audit_log_append_only BEFORE UPDATE ON audit_log
    FOR EACH ROW EXECUTE FUNCTION audit_log_reject_update();
