package com.openelements.openmetrics.audit;

import com.openelements.openmetrics.RequestIds;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

/**
 * Appends audit records (PostgreSQL {@code audit_log}): who did what to which resource, and when. Records are
 * written in the caller's transaction, so they exist exactly when the change they describe was committed; their
 * {@code occurred_at} is the transaction's time, the same as the {@code updated_at} of rows the transaction changed,
 * and their {@code request_id} that of the request that made the change ({@link RequestIds}).
 */
@Service
public class AuditLog {

    private final JdbcTemplate jdbc;

    private final JsonMapper json;

    AuditLog(final JdbcTemplate jdbc, final JsonMapper json) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
        this.json = Objects.requireNonNull(json, "json must not be null");
    }

    /**
     * Records an action a user took in an organization.
     *
     * @param organizationId the organization the action belongs to
     * @param userId the acting user
     * @param action dotted and in the past tense, for example {@code site.timezone_changed}
     * @param targetType the kind of resource acted on, for example {@code site}
     * @param targetId the resource acted on
     * @param details what changed; must not contain personal data, IP addresses or secrets
     */
    public void recordUserAction(final UUID organizationId, final UUID userId, final String action,
            final String targetType, final UUID targetId, final Map<String, String> details) {
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        Objects.requireNonNull(userId, "userId must not be null");
        Objects.requireNonNull(action, "action must not be null");
        Objects.requireNonNull(targetType, "targetType must not be null");
        Objects.requireNonNull(targetId, "targetId must not be null");
        Objects.requireNonNull(details, "details must not be null");
        jdbc.update("""
                INSERT INTO audit_log (occurred_at, organization_id, actor_type, actor_id, action, target_type, target_id,
                                       details, request_id)
                VALUES (now(), ?, 'user', ?, ?, ?, ?, ?::jsonb, ?)
                """, organizationId, userId, action, targetType, targetId, json.writeValueAsString(details),
                RequestIds.current().orElse(null));
    }
}
