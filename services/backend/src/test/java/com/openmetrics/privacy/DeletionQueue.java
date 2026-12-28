package com.openmetrics.privacy;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The deletion queue is global: {@link DeletionScheduling} and {@link DeletionExecution} pick up every open request,
 * not only a test's own. Tests that count what they start call {@link #clear} first, so a request another test class
 * left behind cannot change their counts. It prints what it removes, which names the test that left it.
 */
final class DeletionQueue {

    private DeletionQueue() {
    }

    /** Removes the open deletion requests, with their tasks and jobs, and prints them. */
    static void clear(final JdbcTemplate jdbc) {
        Objects.requireNonNull(jdbc, "jdbc must not be null");
        final List<Map<String, Object>> open = jdbc.queryForList("""
                SELECT id, status, site_id, organization_id, requested_by, scope, requested_at
                FROM deletion_requests WHERE status NOT IN ('completed', 'cancelled')
                """);
        if (open.isEmpty()) {
            return;
        }
        open.forEach(request -> System.out.println("Removing a deletion request another test left: " + request));
        jdbc.update("""
                DELETE FROM jobs WHERE key IN (
                    SELECT prefix || r.id FROM deletion_requests r,
                        unnest(ARRAY['data-deletion-hide:', 'rollup-rebuild:']) AS prefix
                    WHERE r.status NOT IN ('completed', 'cancelled'))
                """);
        jdbc.update("""
                DELETE FROM deletion_tasks WHERE request_id IN (
                    SELECT id FROM deletion_requests WHERE status NOT IN ('completed', 'cancelled'))
                """);
        jdbc.update("DELETE FROM deletion_requests WHERE status NOT IN ('completed', 'cancelled')");
    }
}
