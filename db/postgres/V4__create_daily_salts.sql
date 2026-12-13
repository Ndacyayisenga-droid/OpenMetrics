-- Daily salts for visitor hashing (docs/ARCHITECTURE.md sections 6.1 and 9.3; ADR 008).
--
-- visitor_id = HMAC-SHA256(salt[site_id, local_date], ip || user_agent). One random 32-byte salt
-- per site and site-local date, shared by every instance through this table. A scheduled task
-- creates the next salts and deletes every salt older than the previous local date, so nobody can
-- recompute a stored visitor_id after two days.
--
-- Data lifecycle (section 9): deleted by that task after two days and with the site
-- (ON DELETE CASCADE). Backups contain at most the salts of the backup day and the day before;
-- they age out with the 30-day backup retention.

CREATE TABLE daily_salts (
    site_id    uuid        NOT NULL REFERENCES sites (id) ON DELETE CASCADE,
    local_date date        NOT NULL,
    salt       bytea       NOT NULL CONSTRAINT daily_salts_salt_length_check CHECK (octet_length(salt) = 32),
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (site_id, local_date)
);

-- The cleanup task deletes by date across all sites.
CREATE INDEX daily_salts_local_date_idx ON daily_salts (local_date);
