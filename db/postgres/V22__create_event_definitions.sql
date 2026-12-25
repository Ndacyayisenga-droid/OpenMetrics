-- Event schemas (docs/ARCHITECTURE.md section D2; contracts/openapi.yaml, Event schemas tag): for each event name of
-- a site, the properties it has, their types, which are required and which values are allowed. Every change adds a
-- version; earlier versions stay, so ingest can validate against the latest and tools can read any.
--
-- event_definitions has one row per version, event_property_definitions one row per property of a version. A
-- schema is all the versions of one event name; deleting it deletes them all.
--
-- Data lifecycle (section 9): names, types and texts chosen by admins, no event data; deleted with the site (ON
-- DELETE CASCADE). A deleted account leaves its versions to the site, without a creator. Backed up with the rest of
-- the database.

CREATE TABLE event_definitions (
    id          uuid          PRIMARY KEY DEFAULT uuidv7(),
    site_id     uuid          NOT NULL REFERENCES sites (id) ON DELETE CASCADE,
    -- Same rule as the tracking protocol's event name.
    event_name  varchar(120)  NOT NULL CHECK (event_name ~ '^[A-Za-z0-9_.:-]{1,120}$'),
    version     integer       NOT NULL CHECK (version BETWEEN 1 AND 1000),
    description varchar(500)  CHECK (btrim(description) <> ''),
    created_by  uuid          REFERENCES users (id) ON DELETE SET NULL,
    created_at  timestamptz   NOT NULL DEFAULT now(),
    CONSTRAINT event_definitions_version_key UNIQUE (site_id, event_name, version)
);

CREATE TABLE event_property_definitions (
    definition_id  uuid          NOT NULL REFERENCES event_definitions (id) ON DELETE CASCADE,
    -- Same rule as observed_properties.path: up to 3 segments joined with dots.
    path           varchar(194)  NOT NULL CHECK (path ~ '^[A-Za-z_][A-Za-z0-9_]{0,63}(\.[A-Za-z_][A-Za-z0-9_]{0,63}){0,2}$'),
    type           varchar(20)   NOT NULL CHECK (type IN (
        'string', 'integer', 'decimal', 'boolean', 'string[]', 'integer[]', 'decimal[]', 'boolean[]')),
    required       boolean       NOT NULL DEFAULT false,
    -- A JSON array of strings or numbers matching the type; null for any value of the type.
    allowed_values jsonb         CHECK (jsonb_typeof(allowed_values) = 'array' AND jsonb_array_length(allowed_values) BETWEEN 1 AND 100),
    description    varchar(500)  CHECK (btrim(description) <> ''),
    PRIMARY KEY (definition_id, path),
    CHECK (allowed_values IS NULL OR type NOT IN ('boolean', 'boolean[]'))
);
