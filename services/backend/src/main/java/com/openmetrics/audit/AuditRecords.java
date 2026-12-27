package com.openmetrics.audit;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Reads an organization's audit records, newest first. */
@Repository
class AuditRecords {

    private static final TypeReference<Map<String, String>> DETAILS = new TypeReference<>() {
    };

    private final JdbcTemplate jdbc;

    private final JsonMapper json;

    AuditRecords(final JdbcTemplate jdbc, final JsonMapper json) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
        this.json = Objects.requireNonNull(json, "json must not be null");
    }

    /**
     * Which records to return; every member that is set must match.
     *
     * @param action an action, or the part before its first dot for all of its actions
     * @param targetType the kind of resource
     * @param targetId the resource
     * @param actorId the acting user or staff member
     * @param from the earliest time, inclusive
     * @param to the latest time, exclusive
     */
    record Filter(@Nullable String action, @Nullable String targetType, @Nullable UUID targetId,
            @Nullable UUID actorId, @Nullable Instant from, @Nullable Instant to) {
    }

    /**
     * An audit record with the actor's name.
     *
     * @param id the record
     * @param occurredAt when the action took effect
     * @param actorType {@code user}, {@code staff} or {@code system}
     * @param actorId the user or staff member, or {@code null} for the system
     * @param actorName the user's display name or email, or {@code null}
     * @param action the action
     * @param targetType the kind of resource
     * @param targetId the resource, or {@code null}
     * @param details what changed
     * @param requestId the request that took the action, or {@code null}
     */
    record Row(UUID id, Instant occurredAt, String actorType, @Nullable UUID actorId, @Nullable String actorName,
            String action, String targetType, @Nullable UUID targetId, Map<String, String> details,
            @Nullable String requestId) {
    }

    /**
     * Returns a page of an organization's records, newest first.
     *
     * @param organizationId the organization
     * @param filter which records
     * @param afterId the last record of the previous page, or {@code null}
     * @param limit the most records to return
     * @return the records
     */
    List<Row> page(final UUID organizationId, final Filter filter, final @Nullable UUID afterId, final int limit) {
        final StringBuilder sql = new StringBuilder("""
                SELECT a.id, a.occurred_at, a.actor_type, a.actor_id, coalesce(u.display_name, u.email) AS actor_name,
                       a.action, a.target_type, a.target_id, a.details::text AS details, a.request_id
                FROM audit_log a
                LEFT JOIN users u ON a.actor_type = 'user' AND u.id = a.actor_id
                WHERE a.organization_id = ?""");
        final List<Object> args = new ArrayList<>(List.of(organizationId));
        if (filter.action() != null) {
            if (filter.action().contains(".")) {
                sql.append(" AND a.action = ?");
                args.add(filter.action());
            } else {
                // `_` is a wildcard of LIKE; the prefix is matched literally.
                sql.append(" AND a.action LIKE ?");
                args.add(filter.action().replace("_", "\\_") + ".%");
            }
        }
        if (filter.targetType() != null) {
            sql.append(" AND a.target_type = ?");
            args.add(filter.targetType());
        }
        if (filter.targetId() != null) {
            sql.append(" AND a.target_id = ?");
            args.add(filter.targetId());
        }
        if (filter.actorId() != null) {
            sql.append(" AND a.actor_id = ?");
            args.add(filter.actorId());
        }
        if (filter.from() != null) {
            sql.append(" AND a.occurred_at >= ?");
            args.add(Timestamp.from(filter.from()));
        }
        if (filter.to() != null) {
            sql.append(" AND a.occurred_at < ?");
            args.add(Timestamp.from(filter.to()));
        }
        if (afterId != null) {
            sql.append(" AND a.id < ?");
            args.add(afterId);
        }
        sql.append(" ORDER BY a.id DESC LIMIT ?");
        args.add(limit);
        return jdbc.query(sql.toString(), this::row, args.toArray());
    }

    private Row row(final ResultSet row, final int rowNumber) throws SQLException {
        return new Row(
                row.getObject("id", UUID.class),
                row.getTimestamp("occurred_at").toInstant(),
                row.getString("actor_type"),
                row.getObject("actor_id", UUID.class),
                row.getString("actor_name"),
                row.getString("action"),
                row.getString("target_type"),
                row.getObject("target_id", UUID.class),
                json.readValue(row.getString("details"), DETAILS),
                row.getString("request_id"));
    }
}
