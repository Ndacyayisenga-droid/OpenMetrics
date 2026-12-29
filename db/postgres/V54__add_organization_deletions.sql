-- Organization deletions (docs/ARCHITECTURE.md section 9.2): an owner deletes an organization on its own. The scope
-- 'organization' names the organization and no site; the organization's sites get their own site deletion requests,
-- and the organization is deleted once they are done.

ALTER TABLE deletion_requests
    DROP CONSTRAINT deletion_requests_scope_check,
    ADD CONSTRAINT deletion_requests_scope_check CHECK (scope IN ('account', 'organization', 'site', 'data')),
    DROP CONSTRAINT deletion_requests_scope_target_check,
    ADD CONSTRAINT deletion_requests_scope_target_check CHECK (
        (scope IN ('site', 'data') AND site_id IS NOT NULL AND organization_id IS NOT NULL)
        OR (scope = 'organization' AND site_id IS NULL AND organization_id IS NOT NULL)
        OR (scope = 'account' AND site_id IS NULL AND organization_id IS NULL));

-- At most one open deletion per organization, so two concurrent requests cannot both create one.
CREATE UNIQUE INDEX deletion_requests_one_open_organization_idx ON deletion_requests (organization_id)
    WHERE scope = 'organization' AND status NOT IN ('completed', 'cancelled');
