package com.openmetrics.privacy;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * The per-store tasks of deletion requests ({@code deletion_tasks}): {@code pending → running → verifying →
 * completed}, or {@code failed} with the error, and back to {@code running} when retried. Each start counts as an
 * attempt.
 */
@Component
@OnlyInRoles(Role.WORKER)
class DeletionTasks {

    /** One task. */
    record DeletionTask(UUID id, UUID requestId, String store, String status, int attempts) {
    }

    private final JdbcTemplate jdbc;

    DeletionTasks(final JdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
    }

    /** The tasks of the requests. */
    List<DeletionTask> of(final Collection<UUID> requestIds) {
        if (requestIds.isEmpty()) {
            return List.of();
        }
        return jdbc.query("SELECT id, request_id, store, status, attempts FROM deletion_tasks WHERE request_id = ANY (?)",
                (row, number) -> new DeletionTask(row.getObject("id", UUID.class), row.getObject("request_id", UUID.class),
                        row.getString("store"), row.getString("status"), row.getInt("attempts")),
                (Object) requestIds.toArray(UUID[]::new));
    }

    /** Starts an attempt. */
    void start(final UUID id) {
        jdbc.update("""
                UPDATE deletion_tasks SET status = 'running', attempts = attempts + 1, started_at = now(), last_error = NULL
                WHERE id = ?
                """, id);
    }

    /** The data is deleted; what is left is checked later. */
    void deleted(final UUID id) {
        jdbc.update("UPDATE deletion_tasks SET status = 'verifying' WHERE id = ?", id);
    }

    /** The verification found nothing left. */
    void verified(final UUID id) {
        jdbc.update("""
                UPDATE deletion_tasks SET status = 'completed', verified_at = now(), completed_at = now() WHERE id = ?
                """, id);
    }

    /**
     * The attempt failed.
     *
     * @param error what failed, for the operator; never personal data
     */
    void failed(final UUID id, final String error) {
        jdbc.update("UPDATE deletion_tasks SET status = 'failed', last_error = left(?, 2000) WHERE id = ?", error, id);
    }
}
