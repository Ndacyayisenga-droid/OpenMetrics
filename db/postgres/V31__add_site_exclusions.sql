-- Exclusions (Phase 4, #339; docs/ARCHITECTURE.md features T10 and P8, section 7.7): the page paths and client IP
-- ranges whose events a site does not want. Ingest drops those events before storage, so they are never stored,
-- metered or billed, and only counts them; the client address is compared in memory and never stored or logged.
--
-- - excluded_paths: path patterns as written (/admin/**, /preview/*), checked by the API (PathPattern).
-- - excluded_ip_ranges: IP ranges in canonical CIDR notation (10.0.0.0/8, 2001:db8::/32), checked and normalized by
--   the API. These are the owner's own networks (an office, a CI runner), not visitors' addresses.
--
-- Ingest reads both with the tracking key, so a change applies within its key cache's lifetime (1 minute).
-- Expand only: the previous release ignores the new columns.
ALTER TABLE sites
    ADD COLUMN excluded_paths     text[] NOT NULL DEFAULT '{}' CHECK (cardinality(excluded_paths) <= 50),
    ADD COLUMN excluded_ip_ranges text[] NOT NULL DEFAULT '{}' CHECK (cardinality(excluded_ip_ranges) <= 50);

-- excluded_events: events dropped because of the site's exclusions; acknowledged to the client, never stored.
ALTER TABLE ingest_daily_counts
    ADD COLUMN excluded_events bigint NOT NULL DEFAULT 0 CHECK (excluded_events >= 0);
