-- How ingest checks an environment's events against the site's event schemas (Phase 3, #112;
-- docs/ARCHITECTURE.md feature D3): off (not checked), warn (stored and marked warned) or enforce
-- (rejected). Existing environments keep today's behaviour.
ALTER TABLE environments
    ADD COLUMN validation_mode varchar(8) NOT NULL DEFAULT 'off'
        CHECK (validation_mode IN ('off', 'warn', 'enforce'));
