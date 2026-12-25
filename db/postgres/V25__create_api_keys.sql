-- Secret API keys of an organization (Phase 3, #115; docs/ARCHITECTURE.md feature D7 and section
-- 10.2). The secret (om_sk_ and 40 letters and digits) is shown once and never stored: only its
-- SHA-256 hash and its first 14 characters, which identify the key in lists.
--
-- A rotation moves the hash to previous_key_hash, which works until previous_key_expires_at; a
-- revoked key keeps its row (revoked_at) for the audit log's references and is refused.
--
-- Data lifecycle (section 9): keys go with their organization (ON DELETE CASCADE). Backed up
-- with the rest of the database (section 9.4).
CREATE TABLE api_keys (
    id                      uuid         PRIMARY KEY DEFAULT uuidv7(),
    organization_id         uuid         NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    name                    varchar(100) NOT NULL CHECK (name <> ''),
    scopes                  text[]       NOT NULL CHECK (cardinality(scopes) > 0
                                             AND scopes <@ ARRAY['events:write', 'stats:read']::text[]),
    prefix                  char(14)     NOT NULL CHECK (prefix ~ '^om_sk_[A-Za-z0-9]{8}$'),
    key_hash                bytea        NOT NULL UNIQUE CHECK (octet_length(key_hash) = 32),
    previous_key_hash       bytea        UNIQUE CHECK (octet_length(previous_key_hash) = 32),
    previous_key_expires_at timestamptz,
    created_at              timestamptz  NOT NULL DEFAULT now(),
    last_used_at            timestamptz,
    revoked_at              timestamptz,
    CHECK ((previous_key_hash IS NULL) = (previous_key_expires_at IS NULL))
);

CREATE INDEX api_keys_organization_id_idx ON api_keys (organization_id) WHERE revoked_at IS NULL;
