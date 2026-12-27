-- Custom reports (docs/ARCHITECTURE.md A17; contracts/openapi.yaml, Reports tag): saved report definitions of a
-- site, shared by everyone who can read it. A definition is a report type, metrics, an optional dimension or
-- interval, Stats API `filter` values, a date range rule and a chart. The backend checks every value against
-- the allow-lists of its type before it is stored; the checks here only keep the columns consistent.
--
-- Data lifecycle (section 9): names, filter values and choices made by members, no event data; deleted with
-- the site (ON DELETE CASCADE). A deleted account leaves its reports to the site, without a creator. Backed
-- up with the rest of the database.

CREATE TABLE report_definitions (
    id           uuid         PRIMARY KEY DEFAULT uuidv7(),
    site_id      uuid         NOT NULL REFERENCES sites (id) ON DELETE CASCADE,
    name         varchar(60)  NOT NULL CHECK (name = btrim(name) AND name <> ''),
    type         text         NOT NULL CHECK (type IN ('totals', 'timeseries', 'breakdown')),
    dimension    text         CHECK ((dimension IS NOT NULL) = (type = 'breakdown')),
    time_interval text       CHECK ((time_interval IS NOT NULL) = (type = 'timeseries')
                                 AND (time_interval IS NULL OR time_interval IN ('day', 'hour'))),
    metrics      text[]       NOT NULL CHECK (cardinality(metrics) BETWEEN 1 AND 8),
    filters      text[]       NOT NULL CHECK (cardinality(filters) <= 5),
    range_preset text         NOT NULL,
    range_from   date,
    range_to     date,
    environment  text         NOT NULL,
    row_limit    integer      CHECK ((row_limit IS NOT NULL) = (type = 'breakdown')
                                  AND (row_limit IS NULL OR row_limit BETWEEN 1 AND 100)),
    chart        text         NOT NULL CHECK (chart IN ('number', 'line', 'bar', 'table')),
    created_by   uuid         REFERENCES users (id) ON DELETE SET NULL,
    created_at   timestamptz  NOT NULL DEFAULT now(),
    updated_at   timestamptz  NOT NULL DEFAULT now(),
    CHECK ((range_preset = 'custom') = (range_from IS NOT NULL AND range_to IS NOT NULL)
        AND (range_preset = 'custom' OR (range_from IS NULL AND range_to IS NULL))
        AND (range_from IS NULL OR range_from <= range_to))
);

-- Names are unique per site regardless of case; the index also serves the sorted list.
CREATE UNIQUE INDEX report_definitions_site_name_idx ON report_definitions (site_id, lower(name));

CREATE TRIGGER report_definitions_set_updated_at BEFORE UPDATE ON report_definitions
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();
