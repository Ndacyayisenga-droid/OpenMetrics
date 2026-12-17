-- Event names seen per environment (docs/ARCHITECTURE.md section 7.2): the other half of the observed-properties
-- catalogue (V8), which has a row only for events with properties. Ingest upserts it (insert or move last_seen_at)
-- and counts it against the limit of distinct event names per site.
--
-- Data lifecycle (section 9): names only, no values; deleted with the environment and so with the site
-- (ON DELETE CASCADE). Backed up with the rest of the database.

CREATE TABLE observed_event_names (
    environment_id uuid         NOT NULL REFERENCES environments (id) ON DELETE CASCADE,
    -- Same rule as the tracking protocol's event name.
    event_name     varchar(120) NOT NULL CHECK (event_name ~ '^[A-Za-z0-9_.:-]{1,120}$'),
    first_seen_at  timestamptz  NOT NULL DEFAULT now(),
    last_seen_at   timestamptz  NOT NULL DEFAULT now(),
    PRIMARY KEY (environment_id, event_name),
    CONSTRAINT observed_event_names_seen_check CHECK (last_seen_at >= first_seen_at)
);
