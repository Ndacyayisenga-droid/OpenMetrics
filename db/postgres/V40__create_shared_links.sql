-- Shared dashboard links (Phase 4, #351, A19; ARCHITECTURE.md section 10.2): read-only links to a site's dashboard
-- for people without an account. Only a SHA-256 hash of the link's token is stored, and the optional password only as
-- a PBKDF2 hash. Revoking deletes the row, so the link is refused from the next request on; an expired link is refused
-- by expires_at. Deleting the site deletes its links.
CREATE TABLE shared_links (
    id             uuid        PRIMARY KEY DEFAULT uuidv7(),
    site_id        uuid        NOT NULL REFERENCES sites (id) ON DELETE CASCADE,
    name           varchar(60) NOT NULL CHECK (name <> ''),
    token_hash     bytea       NOT NULL UNIQUE,
    -- The views the link shows (contracts/openapi.yaml, SharedSection).
    sections       text[]      NOT NULL CHECK (cardinality(sections) BETWEEN 1 AND 6
                                    AND sections <@ ARRAY['traffic', 'sources', 'pages', 'locations', 'devices',
                                                          'goals']),
    password_hash  text,
    expires_at     timestamptz,
    last_viewed_at timestamptz,
    created_by     uuid        REFERENCES users (id) ON DELETE SET NULL,
    created_at     timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX shared_links_site ON shared_links (site_id, id);
