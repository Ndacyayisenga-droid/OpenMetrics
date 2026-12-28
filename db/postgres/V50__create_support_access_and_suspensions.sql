-- Consented support access and abuse suspensions (docs/ARCHITECTURE.md feature C9, section 15).
--
-- support_grants: an owner lets staff see the analytics of one site (site_id) or of every site of the organization
-- (site_id null) until expires_at, at most seven days after it was given. Revoking ends it at once. Staff read data
-- only through the Admin API while a grant is in force; each view is a row in admin_audit and a staff record in the
-- organization's audit_log (support_access.viewed).
--
-- suspensions: staff stop the event collection of one site (site_id) or of every site of an organization (site_id
-- null), with an internal reason and a notice that the owners get by notification and email. Ingest refuses the
-- events of a suspended site (403 ingest_suspended) until the suspension is lifted. At most one suspension of the same
-- scope is in force at a time.
--
-- Data lifecycle (section 9): grants and suspensions go with their organization or site. granted_by and revoked_by
-- are user IDs, not foreign keys, so a grant stays readable after its user is deleted; created_by and lifted_by are
-- staff identities as in plan_overrides.

CREATE TABLE support_grants (
    id              uuid         PRIMARY KEY DEFAULT uuidv7(),
    organization_id uuid         NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    site_id         uuid         REFERENCES sites (id) ON DELETE CASCADE,
    note            varchar(500),
    granted_by      uuid         NOT NULL,
    created_at      timestamptz  NOT NULL DEFAULT now(),
    expires_at      timestamptz  NOT NULL,
    revoked_by      uuid,
    revoked_at      timestamptz,
    CONSTRAINT support_grants_expiry_check CHECK (expires_at > created_at
        AND expires_at <= created_at + interval '7 days')
);

CREATE INDEX support_grants_organization_idx ON support_grants (organization_id, expires_at DESC);

CREATE TABLE suspensions (
    id              uuid          PRIMARY KEY DEFAULT uuidv7(),
    organization_id uuid          NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    site_id         uuid          REFERENCES sites (id) ON DELETE CASCADE,
    reason          varchar(500)  NOT NULL CHECK (reason <> ''),
    notice          varchar(1000) NOT NULL CHECK (notice <> ''),
    abuse_flag_id   uuid          REFERENCES abuse_flags (id) ON DELETE SET NULL,
    created_by      varchar(320)  NOT NULL,
    created_at      timestamptz   NOT NULL DEFAULT now(),
    lifted_by       varchar(320),
    lifted_at       timestamptz,
    lift_reason     varchar(500)
);

CREATE INDEX suspensions_organization_idx ON suspensions (organization_id, created_at DESC);
-- One suspension in force per scope; the nil UUID stands for the whole organization.
CREATE UNIQUE INDEX suspensions_in_force_idx ON suspensions
    (organization_id, coalesce(site_id, '00000000-0000-0000-0000-000000000000'::uuid)) WHERE lifted_at IS NULL;
