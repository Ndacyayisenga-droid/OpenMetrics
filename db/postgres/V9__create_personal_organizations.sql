-- A personal organization for every user who has none (docs/ARCHITECTURE.md section 5.6, issue #38).
--
-- From this version on, the backend creates it with the user's profile (PersonalOrganizations in the
-- organizations module). This gives users created before that the same: an organization named
-- after them (display name, otherwise the email address's local part, otherwise "Personal"; at most
-- 100 characters) with the user as owner. Data only; the previous release ignores the new rows.

WITH missing AS MATERIALIZED (
    SELECT u.id AS user_id,
           uuidv7() AS organization_id,
           left(coalesce(nullif(btrim(u.display_name), ''),
                         nullif(btrim(split_part(u.email, '@', 1)), ''),
                         'Personal'), 100) AS name
    FROM users u
    WHERE NOT EXISTS (SELECT 1 FROM memberships m WHERE m.user_id = u.id)
),
created AS (
    INSERT INTO organizations (id, name)
    SELECT organization_id, name FROM missing
)
INSERT INTO memberships (organization_id, user_id, role)
SELECT organization_id, user_id, 'owner' FROM missing;
