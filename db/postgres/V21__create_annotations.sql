-- Annotations (docs/ARCHITECTURE.md section A14; contracts/openapi.yaml, Annotations tag): notes such as a
-- release or a campaign on one day of a site's charts. The day is a date in the site's timezone, not an
-- instant, so an annotation stays on the day it names when the site's timezone changes.
--
-- Data lifecycle (section 9): texts written by members, no event data; deleted with the site (ON DELETE
-- CASCADE). A deleted account leaves its annotations to the site, without a creator. Backed up with the rest
-- of the database.

CREATE TABLE annotations (
    id         uuid          PRIMARY KEY DEFAULT uuidv7(),
    site_id    uuid          NOT NULL REFERENCES sites (id) ON DELETE CASCADE,
    date       date          NOT NULL CHECK (date BETWEEN DATE '2000-01-01' AND DATE '2099-12-31'),
    text       varchar(120)  NOT NULL CHECK (text = btrim(text) AND text <> ''),
    created_by uuid          REFERENCES users (id) ON DELETE SET NULL,
    created_at timestamptz   NOT NULL DEFAULT now()
);

-- Serves the sorted list of a site.
CREATE INDEX annotations_site_date_idx ON annotations (site_id, date, created_at);
