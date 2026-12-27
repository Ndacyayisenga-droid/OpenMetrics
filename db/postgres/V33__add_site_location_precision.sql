-- Location precision (Phase 4, #341; docs/ARCHITECTURE.md feature P8, section 7.7): how precisely ingest stores where
-- a visitor is. city (the default, as before) stores country, region and city; region leaves the city empty; country
-- leaves region and city empty. Events stored before a change keep what they have; reports say which dimensions the
-- site no longer collects.
--
-- Ingest reads it with the tracking key, so a change applies within its key cache's lifetime (1 minute).
-- Expand only: the previous release ignores the new column.
ALTER TABLE sites
    ADD COLUMN location_precision text NOT NULL DEFAULT 'city'
        CHECK (location_precision IN ('city', 'region', 'country'));
