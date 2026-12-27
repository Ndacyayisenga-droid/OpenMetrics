-- Re-applies the deletion journal after a restore (docs/backups.md, "Restore"; docs/ARCHITECTURE.md section 9.2).
--
-- The restored database lacks the deletion requests made after its backup. The journal (journal/*.csv.age, written
-- by every backup run) lists every request that was not cancelled. Each one the restored database does not have is
-- recorded again with its original ID and time, as requested, with the same effects as when it was made: a site is
-- hidden at once (status deleting, hostnames freed, tracking keys expired), an account is blocked, a deleted
-- environment is removed again with its tracking keys, and a data deletion gets its hiding job again, which hides the matching events received before the original request. The
-- deletion scheduler and executor then carry it out again.
--
-- A data deletion the restored database already has, completed before the restore, is not hidden again by this
-- script; its property value is in the journal for as long as backups that hold the data exist. Requests the database already has go on from their restored state.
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
DELETE FROM environments e USING missing m
WHERE m.scope = 'data' AND m.deletes_environment AND e.site_id = m.site_id AND e.name = m.environment;
UPDATE users SET disabled_at = now()
WHERE id IN (SELECT requested_by FROM missing WHERE scope = 'account') AND disabled_at IS NULL;

-- delete_by stays 7 days after the original request; it may already have passed, and the request is then late.
INSERT INTO deletion_requests (id, scope, requested_by, organization_id, site_id, requested_at, delete_by,
    environment, from_date, to_date, event_name, property_path, property_value, received_before, deletes_environment)
SELECT id, scope, requested_by, organization_id, site_id, requested_at, requested_at + interval '7 days',
       environment, from_date, to_date, event_name, property_path, property_value, received_before, deletes_environment
FROM missing;

-- The stores of DeletionRequests.SITE_STORES, ACCOUNT_STORES and DATA_STORES.
INSERT INTO deletion_tasks (request_id, store)
SELECT m.id, s.store
FROM missing m
JOIN (VALUES ('site', 'postgresql'), ('site', 'clickhouse'), ('site', 'query_cache'), ('account', 'postgresql'),
             ('data', 'clickhouse'), ('data', 'query_cache'))
    AS s (scope, store) ON s.scope = m.scope;

-- The hiding job of each data deletion (DeletionRequests.HIDING_JOB), as the API enqueues it.
INSERT INTO jobs (id, type, payload, key, max_attempts)
SELECT uuidv7(), 'data-deletion-hide', jsonb_build_object('request_id', id), 'data-deletion-hide:' || id, 5
FROM missing WHERE scope = 'data'
ON CONFLICT (key) DO NOTHING;

INSERT INTO audit_log (organization_id, actor_type, action, target_type, target_id, details)
SELECT organization_id, 'system', 'deletion_request.reapplied', 'deletion_request', id,
       jsonb_build_object('scope', scope, 'requested_at', requested_at)
FROM missing;

SELECT count(*) AS reapplied FROM missing;

COMMIT;
