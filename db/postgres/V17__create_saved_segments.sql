-- Saved segments (docs/ARCHITECTURE.md section A9; contracts/openapi.yaml, Segments tag): named filter
-- combinations of a site, shared by everyone who can read it. The filters are the Stats API `filter`
-- values, validated by the backend before they are stored.
--
-- Data lifecycle (section 9): names and filter values chosen by members, no event data; deleted with the
-- site (ON DELETE CASCADE). A deleted account leaves its segments to the site, without a creator.
-- Backed up with the rest of the database.

CREATE TABLE saved_segments (
    id         uuid         PRIMARY KEY DEFAULT uuidv7(),
    site_id    uuid         NOT NULL REFERENCES sites (id) ON DELETE CASCADE,
    name       varchar(60)  NOT NULL CHECK (name = btrim(name) AND name <> ''),
    filters    text[]       NOT NULL CHECK (cardinality(filters) BETWEEN 1 AND 5),
    created_by uuid         REFERENCES users (id) ON DELETE SET NULL,
    created_at timestamptz  NOT NULL DEFAULT now()
);

-- Names are unique per site regardless of case; the index also serves the sorted list.
CREATE UNIQUE INDEX saved_segments_site_name_idx ON saved_segments (site_id, lower(name));
