-- Team invitations (Phase 5, #384, C4; ARCHITECTURE.md section 8.1): owners and admins invite people by email with a
-- role. Only a SHA-256 hash of the invitation link's token is stored. An invitation is pending until it is accepted,
-- revoked or past expires_at; resending replaces the token and the expiry. Ended invitations are deleted 30 days after
-- they ended, with the email address they hold. Deleting the organization deletes its invitations.
CREATE TABLE invitations (
    id              uuid         PRIMARY KEY DEFAULT uuidv7(),
    organization_id uuid         NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    -- Stored lowercased; it must match the verified email of the user who accepts.
    email           varchar(254) NOT NULL CHECK (email <> '' AND email = lower(email)),
    role            varchar(20)  NOT NULL CHECK (role IN ('owner', 'admin', 'editor', 'viewer')),
    token_hash      bytea        NOT NULL UNIQUE,
    invited_by      uuid         REFERENCES users (id) ON DELETE SET NULL,
    expires_at      timestamptz  NOT NULL,
    accepted_at     timestamptz,
    accepted_by     uuid         REFERENCES users (id) ON DELETE SET NULL,
    revoked_at      timestamptz,
    created_at      timestamptz  NOT NULL DEFAULT now(),
    updated_at      timestamptz  NOT NULL DEFAULT now(),
    CHECK (accepted_at IS NULL OR revoked_at IS NULL)
);

-- At most one open (neither accepted nor revoked) invitation per organization and address.
CREATE UNIQUE INDEX invitations_open_email ON invitations (organization_id, email)
    WHERE accepted_at IS NULL AND revoked_at IS NULL;

-- The cleanup of ended invitations.
CREATE INDEX invitations_expires_at ON invitations (expires_at);

CREATE TRIGGER invitations_set_updated_at BEFORE UPDATE ON invitations
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();
