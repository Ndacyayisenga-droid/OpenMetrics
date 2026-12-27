-- The editor role (Phase 5, #383; ARCHITECTURE.md section 8.1): between admin and viewer, an editor changes a site's
-- analysis (goals, funnels, report schedules, and anyone's reports, segments and annotations) but not its settings,
-- keys, sharing, data or members.
ALTER TABLE memberships DROP CONSTRAINT memberships_role_check;
ALTER TABLE memberships ADD CONSTRAINT memberships_role_check CHECK (role IN ('owner', 'admin', 'editor', 'viewer'));
