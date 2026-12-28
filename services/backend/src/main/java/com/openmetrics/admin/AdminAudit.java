package com.openmetrics.admin;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

/**
 * Reads and writes {@code admin_audit}: one row per Admin API call (V49). {@link AdminAuditFilter} opens the row
 * before the call runs and completes it with the status afterwards; controllers describe what the call did with
 * {@link #describe}.
 */
@Repository
class AdminAudit {

    /** The request attribute that holds a call's description. */
    static final String ATTRIBUTE = AdminAudit.class.getName() + ".description";

    /**
     * What a call did.
     *
     * @param action for example {@code plan_override.created}
     * @param targetType the kind of target, for example {@code organization}
     * @param targetId the target
     * @param reason why, for writes
     */
    record Description(String action, String targetType, String targetId, @Nullable String reason) {

        Description {
            Objects.requireNonNull(action, "action must not be null");
            Objects.requireNonNull(targetType, "targetType must not be null");
            Objects.requireNonNull(targetId, "targetId must not be null");
        }
    }

    /**
     * One audit row.
     *
     * @param id the row
     * @param at when the call came in
     * @param staffEmail the staff member, or null for a call without a valid token
     * @param method the HTTP method
     * @param path the path
     * @param status the response status; 0 while the call runs, or if the server stopped during it
     * @param action what it did, or null if it was refused
     * @param targetType the kind of target, or null
     * @param targetId the target, or null
     * @param reason why, or null
     */
    record Entry(UUID id, Instant at, @Nullable String staffEmail, String method, String path, int status,
            @Nullable String action, @Nullable String targetType, @Nullable String targetId, @Nullable String reason) {
    }

    private final JdbcTemplate jdbc;

    AdminAudit(final JdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
    }

    /**
     * Describes what the current call did, for its audit row. A later description replaces an earlier one.
     *
     * @param action for example {@code organization.viewed}
     * @param targetType the kind of target
     * @param targetId the target
     * @param reason why, for writes
     */
    static void describe(final String action, final String targetType, final String targetId,
            final @Nullable String reason) {
        RequestContextHolder.currentRequestAttributes().setAttribute(ATTRIBUTE,
                new Description(action, targetType, targetId, reason), RequestAttributes.SCOPE_REQUEST);
    }

    /** Opens the row of a call. */
    UUID open(final @Nullable Staff staff, final String method, final String path, final @Nullable String requestId) {
        return Objects.requireNonNull(jdbc.queryForObject("""
                INSERT INTO admin_audit (staff_subject, staff_email, method, path, status, request_id)
                VALUES (?, ?, ?, ?, 0, ?)
                RETURNING id
                """, UUID.class, staff == null ? null : staff.subject(), staff == null ? null : staff.label(),
                truncate(method, 10), truncate(path, 500), requestId));
    }

    /** Completes the row of a call. */
    void complete(final UUID id, final int status, final @Nullable Description description) {
        jdbc.update("""
                UPDATE admin_audit SET status = ?, action = ?, target_type = ?, target_id = ?, reason = ?
                WHERE id = ?
                """, status, description == null ? null : description.action(),
                description == null ? null : description.targetType(),
                description == null ? null : truncate(description.targetId(), 320),
                description == null || description.reason() == null ? null : truncate(description.reason(), 500), id);
    }

    /**
     * The latest rows, newest first.
     *
     * @param targetType only rows of this kind of target, or null for all
     * @param targetId only rows of this target, or null for all
     * @param limit at most this many
     */
    List<Entry> latest(final @Nullable String targetType, final @Nullable String targetId, final int limit) {
        return jdbc.query("""
                SELECT id, at, staff_email, method, path, status, action, target_type, target_id, reason
                FROM admin_audit
                WHERE (CAST(? AS varchar) IS NULL OR target_type = ?) AND (CAST(? AS varchar) IS NULL OR target_id = ?)
                ORDER BY at DESC, id DESC
                LIMIT ?
                """, (row, number) -> new Entry(row.getObject(1, UUID.class), row.getTimestamp(2).toInstant(),
                row.getString(3), row.getString(4), row.getString(5), row.getInt(6), row.getString(7),
                row.getString(8), row.getString(9), row.getString(10)),
                targetType, targetType, targetId, targetId, limit);
    }

    /**
     * Deletes the rows of calls before a time.
     *
     * @return how many were deleted
     */
    int deleteBefore(final Instant before) {
        return jdbc.update("DELETE FROM admin_audit WHERE at < ?", Timestamp.from(before));
    }

    private static String truncate(final String value, final int length) {
        return value.length() <= length ? value : value.substring(0, length);
    }
}
