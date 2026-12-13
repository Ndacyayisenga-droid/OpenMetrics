-- The observed-properties catalogue (docs/ARCHITECTURE.md section 7.2; ADR 009): which property
-- paths and types were seen per environment and event name. Ingest upserts it (insert or move
-- last_seen_at); Phase 3 builds schema suggestions from it.
--
-- A path seen with two types has two rows. Types distinguish integers and decimals, which ClickHouse
-- stores in the same Float64 map, and record the element type of arrays (`string[]`, ...).
--
-- Data lifecycle (section 9): names and types only, no values; deleted with the environment and so
-- with the site (ON DELETE CASCADE). Backed up with the rest of the database.

CREATE TABLE observed_properties (
    environment_id uuid         NOT NULL REFERENCES environments (id) ON DELETE CASCADE,
    -- Same rule as the tracking protocol's event name.
    event_name     varchar(120) NOT NULL CHECK (event_name ~ '^[A-Za-z0-9_.:-]{1,120}$'),
    -- Flattened path: up to 3 segments of the protocol's property-name rule, joined with dots.
    path           varchar(194) NOT NULL CHECK (path ~ '^[A-Za-z_][A-Za-z0-9_]{0,63}(\.[A-Za-z_][A-Za-z0-9_]{0,63}){0,2}$'),
    type           varchar(20)  NOT NULL CONSTRAINT observed_properties_type_check CHECK (type IN (
        'string', 'integer', 'decimal', 'boolean', 'null',
        'string[]', 'integer[]', 'decimal[]', 'boolean[]')),
    first_seen_at  timestamptz  NOT NULL DEFAULT now(),
    last_seen_at   timestamptz  NOT NULL DEFAULT now(),
    PRIMARY KEY (environment_id, event_name, path, type),
    CONSTRAINT observed_properties_seen_check CHECK (last_seen_at >= first_seen_at)
);
