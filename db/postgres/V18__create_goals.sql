-- Goals (docs/ARCHITECTURE.md section A11; contracts/openapi.yaml, Goals tag): what counts as a conversion on a
-- site. A pageview goal matches a page (path, with * for any characters); an event or revenue goal a custom event
-- name. Conversions are computed from the events at query time, so a changed goal applies to past numbers too.
--
-- Data lifecycle (section 9): names, paths and event names chosen by admins, no event data; deleted with the site
-- (ON DELETE CASCADE). A deleted account leaves its goals to the site, without a creator. Backed up with the rest
-- of the database.

CREATE TABLE goals (
    id         uuid          PRIMARY KEY DEFAULT uuidv7(),
    site_id    uuid          NOT NULL REFERENCES sites (id) ON DELETE CASCADE,
    name       varchar(60)   NOT NULL CHECK (name = btrim(name) AND name <> ''),
    type       text          NOT NULL CHECK (type IN ('pageview', 'event', 'revenue')),
    path       varchar(500)  CHECK (path LIKE '/%'),
    event_name varchar(120)  CHECK (event_name <> 'pageview'),
    count_by   text          NOT NULL DEFAULT 'visits' CHECK (count_by IN ('visits', 'visitors')),
    created_by uuid          REFERENCES users (id) ON DELETE SET NULL,
    created_at timestamptz   NOT NULL DEFAULT now(),
    updated_at timestamptz   NOT NULL DEFAULT now(),
    -- A pageview goal has a path and no event name; the other types an event name and no path.
    CHECK ((type = 'pageview') = (path IS NOT NULL) AND (type = 'pageview') = (event_name IS NULL))
);

-- Names are unique per site regardless of case; the index also serves the sorted list.
CREATE UNIQUE INDEX goals_site_name_idx ON goals (site_id, lower(name));
