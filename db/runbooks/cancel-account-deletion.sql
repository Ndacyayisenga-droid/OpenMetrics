-- Cancels an account deletion during its grace period (docs/ARCHITECTURE.md section 9.2), when the user asks support
-- to keep the account. The admin console does the same (docs/admin.md, "Account deletions"); until it is deployed,
-- support runs this against the production database:
--
--   psql "$DATABASE_URL" -v request_id=<deletion request ID> -v staff_id=<your staff ID> \
--        -f db/runbooks/cancel-account-deletion.sql
--
-- It cancels the request only while it is still `requested`, which it is until the grace period
-- (openmetrics.privacy.account-deletion-grace-period, 24 hours) has passed; afterwards the sites are already being
-- deleted and nothing is changed. In one statement, so all or nothing, it unblocks the account and records the change
-- in the audit log with the staff member as the actor. "INSERT 0 1" means cancelled, "INSERT 0 0" means it was too
-- late or the ID is not an account deletion.

WITH cancelled AS (
    UPDATE deletion_requests SET status = 'cancelled', cancelled_at = now()
    WHERE id = :'request_id' AND scope = 'account' AND status = 'requested'
    RETURNING id, requested_by
), unblocked AS (
    UPDATE users SET disabled_at = NULL
    WHERE id IN (SELECT requested_by FROM cancelled)
    RETURNING id
)
INSERT INTO audit_log (organization_id, actor_type, actor_id, action, target_type, target_id, details)
SELECT NULL, 'staff', :'staff_id', 'deletion_request.status_changed', 'deletion_request', cancelled.id,
       jsonb_build_object('from', 'requested', 'to', 'cancelled',
                          'account_unblocked', (SELECT count(*) FROM unblocked) = 1)
FROM cancelled;
