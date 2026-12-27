-- Do-Not-Track and Global Privacy Control (Phase 4, #340; docs/ARCHITECTURE.md feature T11, section 7.7): whether a
-- site honours the browser signals. Off by default, so nothing changes for existing sites. When on, ingest drops
-- every event of a request with the header DNT: 1 or Sec-GPC: 1 (counted as excluded_events, never stored), and the
-- tracking snippet carries data-dnt, with which the tracking script sends nothing from such a browser.
--
-- Ingest reads it with the tracking key, so a change applies within its key cache's lifetime (1 minute).
-- Expand only: the previous release ignores the new column.
ALTER TABLE sites
    ADD COLUMN respect_dnt boolean NOT NULL DEFAULT false;
