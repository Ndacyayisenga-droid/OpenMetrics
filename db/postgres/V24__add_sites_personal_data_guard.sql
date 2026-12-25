-- What ingest does with events whose property values look like personal data (Phase 3, #114;
-- docs/ARCHITECTURE.md feature D11): warn (stored, marked warned; the default) or block (rejected).
ALTER TABLE sites
    ADD COLUMN personal_data_guard varchar(5) NOT NULL DEFAULT 'warn'
        CHECK (personal_data_guard IN ('warn', 'block'));
