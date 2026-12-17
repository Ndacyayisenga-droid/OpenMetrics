-- When each environment's first accepted event arrived (docs/ARCHITECTURE.md section 14.2): the time to first event
-- is first_event_at minus the site's created_at, and the activation rate counts sites whose first event came within
-- 24 hours of creation. It stays when the events themselves pass the retention period. The previous release does
-- not read it (expand only).
ALTER TABLE environments ADD COLUMN first_event_at timestamptz;

-- Environments that already received events: ingest's observed-event-names catalogue (V12) has the receive time of
-- each name's first event, so the earliest of them is the environment's first event.
UPDATE environments e
SET first_event_at = o.first_seen_at
FROM (SELECT environment_id, min(first_seen_at) AS first_seen_at FROM observed_event_names GROUP BY environment_id) o
WHERE o.environment_id = e.id;

-- From now on, each name ingest adds to the catalogue moves the environment's first event to its first-seen time if
-- that is earlier. Ingest adds a name with its first stored event, so the first name sets the first event. A trigger
-- keeps ingest free of the sites module (section 5.3: it only resolves tracking keys there). Only new names fire it:
-- the catalogue's later upserts of a known name update the row instead of inserting one.
CREATE FUNCTION set_environment_first_event_at() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    UPDATE environments
    SET first_event_at = NEW.first_seen_at
    WHERE id = NEW.environment_id AND (first_event_at IS NULL OR first_event_at > NEW.first_seen_at);
    RETURN NULL;
END;
$$;

CREATE TRIGGER observed_event_names_set_first_event_at AFTER INSERT ON observed_event_names
    FOR EACH ROW EXECUTE FUNCTION set_environment_first_event_at();
