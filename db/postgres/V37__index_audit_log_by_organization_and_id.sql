-- The audit log API (listAuditRecords, #347) pages an organization's records newest first by ID (uuidv7, so in the
-- order they were written), with the ID of the previous page's last record as the cursor.
CREATE INDEX audit_log_organization_id_idx ON audit_log (organization_id, id DESC);
