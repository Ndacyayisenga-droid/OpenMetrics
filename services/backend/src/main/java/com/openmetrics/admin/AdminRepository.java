package com.openmetrics.admin;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The account metadata staff see (organizations, members, sites, event limit states) and {@code abuse_flags}. Reads
 * no analytics data.
 */
@Repository
class AdminRepository {

    /** The most organizations a search returns. */
    static final int SEARCH_LIMIT = 25;

    /**
     * An organization found by a search.
     *
     * @param id the organization
     * @param name its name
     * @param createdAt when it was created
     * @param members how many members it has
     * @param sites how many sites it has
     * @param openAbuseFlags how many unresolved abuse flags it has
     */
    record Found(UUID id, String name, Instant createdAt, int members, int sites, int openAbuseFlags) {
    }

    /**
     * An organization's own columns.
     *
     * @param id the organization
     * @param name its name
     * @param createdAt when it was created
     * @param requireMfa whether it requires a second factor of its members
     */
    record Organization(UUID id, String name, Instant createdAt, boolean requireMfa) {
    }

    /**
     * A member.
     *
     * @param userId the user
     * @param email the email address
     * @param displayName the name, or null
     * @param role the role
     * @param joinedAt when they joined
     * @param disabled whether their account's deletion was requested
     */
    record Member(UUID userId, String email, @Nullable String displayName, String role, Instant joinedAt,
            boolean disabled) {
    }

    /**
     * A site.
     *
     * @param id the site
     * @param name its name
     * @param status {@code active} or {@code deleting}
     * @param createdAt when it was created
     * @param hostnames its hostnames
     */
    record Site(UUID id, String name, String status, Instant createdAt, List<String> hostnames) {

        Site {
            hostnames = List.copyOf(hostnames);
        }
    }

    /**
     * The event limit state of one scope, as last evaluated.
     *
     * @param scope {@code production} or {@code non_production}
     * @param state {@code normal}, {@code soft}, {@code grace} or {@code hard}
     * @param events billable events in the period
     * @param allowance the allowance, or null for no limit
     * @param periodStartsOn the period's first day
     * @param periodEndsOn its last day
     * @param graceEndsAt when the grace period ends, or null
     */
    record Quota(String scope, String state, long events, @Nullable Long allowance, LocalDate periodStartsOn,
            LocalDate periodEndsOn, @Nullable Instant graceEndsAt) {
    }

    /**
     * An abuse flag.
     *
     * @param id the flag
     * @param organizationId the organization
     * @param category the kind of abuse
     * @param note what staff noted
     * @param createdBy who flagged it
     * @param createdAt when
     * @param resolvedBy who resolved it, or null
     * @param resolvedAt when, or null
     * @param resolution how, or null
     */
    record AbuseFlag(UUID id, UUID organizationId, String category, String note, String createdBy, Instant createdAt,
            @Nullable String resolvedBy, @Nullable Instant resolvedAt, @Nullable String resolution) {
    }

    private static final String FLAG_COLUMNS = """
            SELECT id, organization_id, category, note, created_by, created_at, resolved_by, resolved_at, resolution
            FROM abuse_flags
            """;

    private final JdbcTemplate jdbc;

    AdminRepository(final JdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
    }

    /**
     * Finds organizations by an exact ID, an exact member email address, an exact site hostname or a part of the name,
     * case ignored; newest first.
     *
     * @param query what to look for
     * @return at most {@link #SEARCH_LIMIT} organizations
     */
    List<Found> search(final String query) {
        final String trimmed = query.strip();
        final UUID id = uuid(trimmed);
        final String pattern = "%" + trimmed.toLowerCase(Locale.ROOT)
                .replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        return jdbc.query("""
                SELECT o.id, o.name, o.created_at,
                       (SELECT count(*) FROM memberships m WHERE m.organization_id = o.id),
                       (SELECT count(*) FROM sites s WHERE s.organization_id = o.id),
                       (SELECT count(*) FROM abuse_flags f WHERE f.organization_id = o.id AND f.resolved_at IS NULL)
                FROM organizations o
                WHERE o.id = ?
                   OR lower(o.name) LIKE ?
                   OR EXISTS (SELECT 1 FROM memberships m JOIN users u ON u.id = m.user_id
                              WHERE m.organization_id = o.id AND lower(u.email) = lower(?))
                   OR EXISTS (SELECT 1 FROM site_hostnames h WHERE h.organization_id = o.id AND h.hostname = lower(?))
                ORDER BY o.created_at DESC, o.id DESC
                LIMIT ?
                """, (row, number) -> new Found(row.getObject(1, UUID.class), row.getString(2), instant(row, 3),
                row.getInt(4), row.getInt(5), row.getInt(6)), id, pattern, trimmed, trimmed, SEARCH_LIMIT);
    }

    /** An organization's own columns. */
    Optional<Organization> organization(final UUID id) {
        return jdbc.query("SELECT id, name, created_at, require_mfa FROM organizations WHERE id = ?",
                (row, number) -> new Organization(row.getObject(1, UUID.class), row.getString(2), instant(row, 3),
                        row.getBoolean(4)), id).stream().findFirst();
    }

    /** The organization's members, owners first, then by email address. */
    List<Member> members(final UUID organizationId) {
        return jdbc.query("""
                SELECT u.id, u.email, u.display_name, m.role, m.created_at, u.disabled_at IS NOT NULL
                FROM memberships m JOIN users u ON u.id = m.user_id
                WHERE m.organization_id = ?
                ORDER BY CASE m.role WHEN 'owner' THEN 0 WHEN 'admin' THEN 1 WHEN 'editor' THEN 2 ELSE 3 END, u.email
                """, (row, number) -> new Member(row.getObject(1, UUID.class), row.getString(2), row.getString(3),
                row.getString(4), instant(row, 5), row.getBoolean(6)), organizationId);
    }

    /** The organization's sites, oldest first, with their hostnames. */
    List<Site> sites(final UUID organizationId) {
        return jdbc.query("""
                SELECT s.id, s.name, s.status, s.created_at,
                       ARRAY(SELECT h.hostname FROM site_hostnames h WHERE h.site_id = s.id ORDER BY h.hostname)
                FROM sites s
                WHERE s.organization_id = ?
                ORDER BY s.created_at, s.id
                """, (row, number) -> new Site(row.getObject(1, UUID.class), row.getString(2), row.getString(3),
                instant(row, 4), strings(row.getArray(5))), organizationId);
    }

    /** The organization's event limit states, production first. */
    List<Quota> quotas(final UUID organizationId) {
        return jdbc.query("""
                SELECT scope, state, events, allowance, period_starts_on, period_ends_on, grace_ends_at
                FROM organization_quotas
                WHERE organization_id = ?
                ORDER BY scope DESC
                """, (row, number) -> {
                    final long allowance = row.getLong(4);
                    final Long limit = row.wasNull() ? null : allowance;
                    final Timestamp graceEndsAt = row.getTimestamp(7);
                    return new Quota(row.getString(1), row.getString(2), row.getLong(3), limit,
                            row.getObject(5, LocalDate.class), row.getObject(6, LocalDate.class),
                            graceEndsAt == null ? null : graceEndsAt.toInstant());
                }, organizationId);
    }

    /** The organization's abuse flags, newest first. */
    List<AbuseFlag> flags(final UUID organizationId) {
        return jdbc.query(FLAG_COLUMNS + " WHERE organization_id = ? ORDER BY created_at DESC, id DESC",
                AdminRepository::flag, organizationId);
    }

    /** Adds an abuse flag. */
    AbuseFlag flag(final UUID organizationId, final String category, final String note, final String createdBy) {
        return Objects.requireNonNull(jdbc.queryForObject("""
                INSERT INTO abuse_flags (organization_id, category, note, created_by) VALUES (?, ?, ?, ?)
                RETURNING id, organization_id, category, note, created_by, created_at, resolved_by, resolved_at,
                          resolution
                """, AdminRepository::flag, organizationId, category, note, createdBy));
    }

    /**
     * Resolves a flag unless it is resolved already.
     *
     * @return the flag as it is then, or empty if the organization has no such flag
     */
    Optional<AbuseFlag> resolve(final UUID organizationId, final UUID id, final String resolution,
            final String resolvedBy) {
        jdbc.update("""
                UPDATE abuse_flags SET resolved_by = ?, resolved_at = now(), resolution = ?
                WHERE organization_id = ? AND id = ? AND resolved_at IS NULL
                """, resolvedBy, resolution, organizationId, id);
        return jdbc.query(FLAG_COLUMNS + " WHERE organization_id = ? AND id = ?", AdminRepository::flag,
                organizationId, id).stream().findFirst();
    }

    private static AbuseFlag flag(final ResultSet row, final int number) throws SQLException {
        final Timestamp resolvedAt = row.getTimestamp("resolved_at");
        return new AbuseFlag(row.getObject("id", UUID.class), row.getObject("organization_id", UUID.class),
                row.getString("category"), row.getString("note"), row.getString("created_by"),
                row.getTimestamp("created_at").toInstant(), row.getString("resolved_by"),
                resolvedAt == null ? null : resolvedAt.toInstant(), row.getString("resolution"));
    }

    private static Instant instant(final ResultSet row, final int column) throws SQLException {
        return row.getTimestamp(column).toInstant();
    }

    private static List<String> strings(final Array array) throws SQLException {
        return Arrays.stream((Object[]) array.getArray()).map(String::valueOf).toList();
    }

    private static @Nullable UUID uuid(final String value) {
        try {
            return value.length() == 36 ? UUID.fromString(value) : null;
        } catch (final IllegalArgumentException exception) {
            return null;
        }
    }
}
