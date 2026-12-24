-- Funnels (docs/ARCHITECTURE.md section A12; contracts/openapi.yaml, Funnels tag): steps a visit goes through in
-- order. A step matches a page (path, with * for any characters) or a custom event name, like a goal. The visits at
-- each step are computed from the events at query time (windowFunnel), so changed steps apply to past numbers too.
--
-- Data lifecycle (section 9): names, paths and event names chosen by admins, no event data; deleted with the site
-- (ON DELETE CASCADE), steps with their funnel. A deleted account leaves its funnels to the site, without a creator.
-- Backed up with the rest of the database.

CREATE TABLE funnels (
    id         uuid          PRIMARY KEY DEFAULT uuidv7(),
    site_id    uuid          NOT NULL REFERENCES sites (id) ON DELETE CASCADE,
    name       varchar(60)   NOT NULL CHECK (name = btrim(name) AND name <> ''),
    created_by uuid          REFERENCES users (id) ON DELETE SET NULL,
    created_at timestamptz   NOT NULL DEFAULT now(),
    updated_at timestamptz   NOT NULL DEFAULT now()
);

-- Names are unique per site regardless of case; the index also serves the sorted list.
CREATE UNIQUE INDEX funnels_site_name_idx ON funnels (site_id, lower(name));

CREATE TABLE funnel_steps (
    funnel_id  uuid          NOT NULL REFERENCES funnels (id) ON DELETE CASCADE,
    -- 1 for the first step; a funnel has 2 to 8 steps.
    position   smallint      NOT NULL CHECK (position BETWEEN 1 AND 8),
    type       text          NOT NULL CHECK (type IN ('pageview', 'event')),
    path       varchar(500)  CHECK (path LIKE '/%'),
    event_name varchar(120)  CHECK (event_name <> 'pageview'),
    PRIMARY KEY (funnel_id, position),
    -- A pageview step has a path and no event name; an event step an event name and no path.
    CHECK ((type = 'pageview') = (path IS NOT NULL) AND (type = 'pageview') = (event_name IS NULL))
);
