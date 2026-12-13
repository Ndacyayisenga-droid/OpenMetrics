-- Sites, their hostnames, environments and public tracking keys (docs/ARCHITECTURE.md sections
-- 8.1 and 10.2; ADR 017).
--
-- Data lifecycle (section 9): a site deletion request disables the site and its keys at once
-- (status = 'deleting', keys expired) and deletes the rows in its PostgreSQL task; hostnames,
-- environments and keys go with their site, sites with their organization (ON DELETE CASCADE).
-- Backed up with the rest of the database (section 9.4).

-- A website or app that sends events. `deleting`: a deletion request exists; the API no longer
-- shows the site and its keys are disabled.
CREATE TABLE sites (
    id              uuid         PRIMARY KEY DEFAULT uuidv7(),
    organization_id uuid         NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    name            varchar(100) NOT NULL CHECK (name <> ''),
    -- IANA name; the application checks it against its timezone database.
    timezone        varchar(64)  NOT NULL CHECK (timezone ~ '^[A-Za-z][A-Za-z0-9_+-]*(/[A-Za-z0-9_+-]+)*$'),
    status          varchar(20)  NOT NULL DEFAULT 'active' CONSTRAINT sites_status_check CHECK (status IN ('active', 'deleting')),
    created_at      timestamptz  NOT NULL DEFAULT now(),
    updated_at      timestamptz  NOT NULL DEFAULT now(),
    -- Target of the composite foreign key from site_hostnames.
    CONSTRAINT sites_id_organization_id_key UNIQUE (id, organization_id)
);

CREATE INDEX sites_organization_id_idx ON sites (organization_id);

CREATE TRIGGER sites_set_updated_at BEFORE UPDATE ON sites
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

-- Hostnames a site's browser events may come from (exact match, lowercase, ASCII form). A
-- hostname belongs to at most one site per organization, so organization_id is repeated here
-- (kept consistent with the site by the composite foreign key).
CREATE TABLE site_hostnames (
    site_id         uuid         NOT NULL,
    organization_id uuid         NOT NULL,
    hostname        varchar(253) NOT NULL CHECK (hostname <> '' AND hostname = lower(hostname)),
    created_at      timestamptz  NOT NULL DEFAULT now(),
    PRIMARY KEY (site_id, hostname),
    CONSTRAINT site_hostnames_site_fkey FOREIGN KEY (site_id, organization_id)
        REFERENCES sites (id, organization_id) ON DELETE CASCADE,
    CONSTRAINT site_hostnames_organization_hostname_key UNIQUE (organization_id, hostname)
);

-- An environment of a site. Phase 1: exactly one, `production`, created with the site in the
-- same transaction; Phase 3 adds more.
CREATE TABLE environments (
    id         uuid        PRIMARY KEY DEFAULT uuidv7(),
    site_id    uuid        NOT NULL REFERENCES sites (id) ON DELETE CASCADE,
    name       varchar(32) NOT NULL CHECK (name ~ '^[a-z][a-z0-9_-]{0,31}$'),
    created_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT environments_site_id_name_key UNIQUE (site_id, name)
);

-- Public tracking keys (om_pk_...): identifiers, not secrets, so stored in plain text. They can
-- never read data (section 10.2).
--
-- A key works while expires_at is null (the current key) or in the future (the previous key
-- during its rotation grace period). Rotation sets the current key's expires_at to now() plus
-- the grace period and inserts a new current key; deleting the site sets expires_at = now() on
-- all of its keys.
CREATE TABLE tracking_keys (
    id             uuid        PRIMARY KEY DEFAULT uuidv7(),
    environment_id uuid        NOT NULL REFERENCES environments (id) ON DELETE CASCADE,
    key            varchar(70) NOT NULL CHECK (key ~ '^om_pk_[A-Za-z0-9]{16,64}$'),
    created_at     timestamptz NOT NULL DEFAULT now(),
    expires_at     timestamptz,
    -- Also the index for resolving a key on every tracking request (ingest, sites :: tracking-keys).
    CONSTRAINT tracking_keys_key_key UNIQUE (key)
);

-- At most one current key per environment.
CREATE UNIQUE INDEX tracking_keys_one_current_per_environment_idx
    ON tracking_keys (environment_id) WHERE expires_at IS NULL;
