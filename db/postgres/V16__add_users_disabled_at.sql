-- Account deletion (docs/ARCHITECTURE.md section 9.2, DELETE /api/v1/me): the account is blocked as soon as its
-- deletion is requested, and its profile is deleted when the request runs. Support can cancel the request during the
-- grace period, which unblocks the account (db/runbooks/cancel-account-deletion.sql).
--
-- Data lifecycle (section 9): a timestamp of the user's profile, deleted with it.

ALTER TABLE users ADD COLUMN disabled_at timestamptz;

-- At most one open account deletion per user, so two concurrent requests cannot both create one.
CREATE UNIQUE INDEX deletion_requests_one_open_account_idx ON deletion_requests (requested_by)
    WHERE scope = 'account' AND status NOT IN ('completed', 'cancelled');
