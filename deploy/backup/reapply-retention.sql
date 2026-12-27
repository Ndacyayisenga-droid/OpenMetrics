-- Re-applies the sites' retention periods after a restore (docs/backups.md, "Restore"; docs/ARCHITECTURE.md
-- section 9.1).
--
-- A lowered retention period hides older data at once and the daily retention job deletes it. A restored database
-- has the periods of its backup, so a period lowered after it would bring that data back. The newest backup run's
-- periods (retention/*.csv.age) are set again on every site whose restored period differs, and a retention run is
-- enqueued at once, so the data is hidden again by the stats queries and deleted again by the job. A raised period
-- is set again too; data the job had already deleted stays deleted. Sites that are not in the restored database are
-- skipped.
--
-- Run by restore.sh with psql, after `\copy retention FROM ...` into the temporary table it creates.

BEGIN;

CREATE TEMPORARY TABLE changed ON COMMIT DROP AS
SELECT s.id, s.organization_id, s.retention_months AS restored_months, r.retention_months
FROM sites s
JOIN retention r ON r.site_id = s.id
WHERE s.retention_months <> r.retention_months;

UPDATE sites s SET retention_months = c.retention_months, updated_at = now()
FROM changed c WHERE s.id = c.id;

-- RetentionEnforcement.TYPE; its handler reads no payload. The key differs from RetentionScheduling's daily keys, so a
-- run of the same day that the restored database already has doesn't stop this one.
INSERT INTO jobs (id, type, key, max_attempts)
SELECT uuidv7(), 'retention-enforcement', 'retention-enforcement:restore:' || to_char(now() AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24MISS"Z"'), 5
WHERE EXISTS (SELECT 1 FROM changed)
ON CONFLICT (key) DO NOTHING;

INSERT INTO audit_log (organization_id, actor_type, action, target_type, target_id, details)
SELECT organization_id, 'system', 'site.retention_reapplied', 'site', id,
       jsonb_build_object('from_months', restored_months::text, 'to_months', retention_months::text)
FROM changed;

SELECT count(*) AS retention_reapplied FROM changed;

COMMIT;
