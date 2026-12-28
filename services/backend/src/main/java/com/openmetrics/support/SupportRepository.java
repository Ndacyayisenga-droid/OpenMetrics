package com.openmetrics.support;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Reads and writes {@code support_grants} and {@code suspensions}. */
@Repository
class SupportRepository {

    /** The audit action of a staff view through a grant; its target is the grant. */
    static final String VIEWED = "support_access.viewed";

    private static final String GRANT_COLUMNS = """
            g.id, g.organization_id, g.site_id, g.note, g.granted_by, g.created_at, g.expires_at, g.revoked_at,
            (SELECT count(*) FROM audit_log a
             WHERE a.target_type = 'support_grant' AND a.target_id = g.id AND a.action = '%s') AS views,
            (SELECT max(a.occurred_at) FROM audit_log a
             WHERE a.target_type = 'support_grant' AND a.target_id = g.id AND a.action = '%s') AS last_viewed_at
            """.formatted(VIEWED, VIEWED);

    private static final String SUSPENSION_COLUMNS = """
            id, organization_id, site_id, reason, notice, abuse_flag_id, created_by, created_at, lifted_by, lifted_at,
            lift_reason
            """;

    private final JdbcTemplate jdbc;

    SupportRepository(final JdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
    }

    boolean siteInOrganization(final UUID organizationId, final UUID siteId) {
        return !jdbc.queryForList("SELECT 1 FROM sites WHERE id = ? AND organization_id = ? AND status = 'active'",
                Integer.class, siteId, organizationId).isEmpty();
    }

    boolean flagInOrganization(final UUID organizationId, final UUID flagId) {
        return !jdbc.queryForList("SELECT 1 FROM abuse_flags WHERE id = ? AND organization_id = ?", Integer.class,
                flagId, organizationId).isEmpty();
    }

    List<SupportGrant> grants(final UUID organizationId, final Instant since) {
        return jdbc.query("SELECT " + GRANT_COLUMNS + """
                FROM support_grants g
                WHERE g.organization_id = ? AND g.expires_at > ?
                ORDER BY g.created_at DESC, g.id DESC
                """, SupportRepository::grant, organizationId, Timestamp.from(since));
    }

    List<SupportGrant> grantsInForce(final UUID organizationId, final Instant now) {
        return jdbc.query("SELECT " + GRANT_COLUMNS + """
                FROM support_grants g
                WHERE g.organization_id = ? AND g.revoked_at IS NULL AND g.created_at <= ? AND g.expires_at > ?
                ORDER BY g.created_at DESC, g.id DESC
                """, SupportRepository::grant, organizationId, Timestamp.from(now), Timestamp.from(now));
    }

    Optional<SupportGrant> grant(final UUID organizationId, final UUID grantId) {
        return jdbc.query("SELECT " + GRANT_COLUMNS + """
                FROM support_grants g WHERE g.organization_id = ? AND g.id = ?
                """, SupportRepository::grant, organizationId, grantId).stream().findFirst();
    }

    UUID insertGrant(final UUID organizationId, final @Nullable UUID siteId, final @Nullable String note,
            final UUID grantedBy, final Instant createdAt, final Instant expiresAt) {
        return Objects.requireNonNull(jdbc.queryForObject("""
                INSERT INTO support_grants (organization_id, site_id, note, granted_by, created_at, expires_at)
                VALUES (?, ?, ?, ?, ?, ?) RETURNING id
                """, UUID.class, organizationId, siteId, note, grantedBy, Timestamp.from(createdAt),
                Timestamp.from(expiresAt)));
    }

    boolean revokeGrant(final UUID grantId, final UUID revokedBy, final Instant now) {
        return jdbc.update("""
                UPDATE support_grants SET revoked_by = ?, revoked_at = ?
                WHERE id = ? AND revoked_at IS NULL AND expires_at > ?
                """, revokedBy, Timestamp.from(now), grantId, Timestamp.from(now)) == 1;
    }

    List<Suspension> suspensions(final UUID organizationId, final int limit) {
        return jdbc.query("SELECT " + SUSPENSION_COLUMNS + """
                FROM suspensions WHERE organization_id = ?
                ORDER BY lifted_at IS NOT NULL, created_at DESC, id DESC
                LIMIT ?
                """, SupportRepository::suspension, organizationId, limit);
    }

    Optional<Suspension> suspension(final UUID suspensionId) {
        return jdbc.query("SELECT " + SUSPENSION_COLUMNS + " FROM suspensions WHERE id = ?",
                SupportRepository::suspension, suspensionId).stream().findFirst();
    }

    UUID insertSuspension(final UUID organizationId, final @Nullable UUID siteId, final String reason,
            final String notice, final @Nullable UUID abuseFlagId, final String createdBy, final Instant now) {
        return Objects.requireNonNull(jdbc.queryForObject("""
                INSERT INTO suspensions (organization_id, site_id, reason, notice, abuse_flag_id, created_by, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING id
                """, UUID.class, organizationId, siteId, reason, notice, abuseFlagId, createdBy,
                Timestamp.from(now)));
    }

    boolean liftSuspension(final UUID suspensionId, final String liftedBy, final String reason, final Instant now) {
        return jdbc.update("""
                UPDATE suspensions SET lifted_by = ?, lifted_at = ?, lift_reason = ?
                WHERE id = ? AND lifted_at IS NULL
                """, liftedBy, Timestamp.from(now), reason, suspensionId) == 1;
    }

    private static SupportGrant grant(final ResultSet row, final int number) throws SQLException {
        return new SupportGrant(row.getObject("id", UUID.class), row.getObject("organization_id", UUID.class),
                row.getObject("site_id", UUID.class), row.getString("note"),
                row.getObject("granted_by", UUID.class), instant(row, "created_at"), instant(row, "expires_at"),
                nullableInstant(row, "revoked_at"), row.getInt("views"), nullableInstant(row, "last_viewed_at"));
    }

    private static Suspension suspension(final ResultSet row, final int number) throws SQLException {
        return new Suspension(row.getObject("id", UUID.class), row.getObject("organization_id", UUID.class),
                row.getObject("site_id", UUID.class), row.getString("reason"), row.getString("notice"),
                row.getObject("abuse_flag_id", UUID.class), row.getString("created_by"), instant(row, "created_at"),
                row.getString("lifted_by"), nullableInstant(row, "lifted_at"), row.getString("lift_reason"));
    }

    private static Instant instant(final ResultSet row, final String column) throws SQLException {
        return Objects.requireNonNull(row.getTimestamp(column), column).toInstant();
    }

    private static @Nullable Instant nullableInstant(final ResultSet row, final String column) throws SQLException {
        final @Nullable Timestamp value = row.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }
}
