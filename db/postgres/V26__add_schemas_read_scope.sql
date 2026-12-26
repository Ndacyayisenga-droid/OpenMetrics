-- The API key scope schemas:read (Phase 3, #126; docs/ARCHITECTURE.md feature D9): reads a site's
-- event schemas, for the openmetrics CLI's validate and pull-types. Only widens the allowed scopes,
-- so keys stored before keep working.
ALTER TABLE api_keys DROP CONSTRAINT api_keys_scopes_check;
ALTER TABLE api_keys ADD CONSTRAINT api_keys_scopes_check CHECK (cardinality(scopes) > 0
    AND scopes <@ ARRAY['events:write', 'stats:read', 'schemas:read']::text[]);
