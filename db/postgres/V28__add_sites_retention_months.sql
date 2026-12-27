-- Per-site retention (Phase 4, #336; docs/ARCHITECTURE.md sections 9.1 and P4): how many months of a site's data
-- are kept. The query layer hides older data at once, and the daily retention job deletes it from ClickHouse. 24
-- months is the approved default and the most any site keeps (the ClickHouse TTLs stay at 24 months as a safety
-- net).
ALTER TABLE sites ADD COLUMN retention_months smallint NOT NULL DEFAULT 24
    CHECK (retention_months IN (1, 3, 6, 12, 24));
