-- Re-applies the deletion journal after a restore (docs/backups.md, "Restore"; docs/ARCHITECTURE.md section 9.2).
--
-- The restored database lacks the deletion requests made after its backup. The journal (journal/*.csv.age, written
-- by every backup run) lists every request that was not cancelled. Each one the restored database does not have is
-- recorded again with its original ID and time, as requested, with the same effects as when it was made: a site is
-- hidden at once (status deleting, hostnames freed, tracking keys expired) and an account is blocked. The deletion
-- scheduler and executor then carry it out again. Requests the database already has go on from their restored state.
--
-- Run by restore.sh with psql, after `\copy journal FROM ...` into the temporary table below.

BEGIN;

CREATE TEMPORARY TABLE missing ON COMMIT DROP AS
SELECT j.*
FROM journal j
WHERE NOT EXISTS (SELECT 1 FROM deletion_requests r WHERE r.id = j.id);

UPDATE sites SET status = 'deleting' WHERE id IN (SELECT site_id FROM missing WHERE scope = 'site');
DELETE FROM site_hostnames WHERE site_id IN (SELECT site_id FROM missing WHERE scope = 'site');
UPDATE tracking_keys SET expires_at = now()
WHERE environment_id IN (SELECT e.id FROM environments e JOIN missing m ON m.scope = 'site' AND e.site_id = m.site_id)
  AND (expires_at IS NULL OR expires_at > now());
UPDATE users SET disabled_at = now()
WHERE id IN (SELECT requested_by FROM missing WHERE scope = 'account') AND disabled_at IS NULL;

INSERT INTO deletion_requests (id, scope, requested_by, organization_id, site_id, requested_at, delete_by)
SELECT id, scope, requested_by, organization_id, site_id, requested_at, requested_at + interval '7 days'
FROM missing;

-- The stores of DeletionRequests.SITE_STORES and ACCOUNT_STORES.
INSERT INTO deletion_tasks (request_id, store)
SELECT m.id, s.store
FROM missing m
JOIN (VALUES ('site', 'postgresql'), ('site', 'clickhouse'), ('site', 'query_cache'), ('account', 'postgresql'))
    AS s (scope, store) ON s.scope = m.scope;

INSERT INTO audit_log (organization_id, actor_type, action, target_type, target_id, details)
SELECT organization_id, 'system', 'deletion_request.reapplied', 'deletion_request', id,
       jsonb_build_object('scope', scope, 'requested_at', requested_at)
FROM missing;

SELECT count(*) AS reapplied FROM missing;

COMMIT;
