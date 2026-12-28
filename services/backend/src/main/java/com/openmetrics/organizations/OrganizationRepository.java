package com.openmetrics.organizations;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

/**
 * Organizations and memberships in PostgreSQL ({@code organizations}, {@code memberships}). Every read is scoped to
 * a user's memberships, so it returns nothing for organizations the user does not belong to.
 */
@Repository
class OrganizationRepository {

    private static final RowMapper<MemberOrganization> MEMBER_ORGANIZATION = OrganizationRepository::memberOrganization;

    private final JdbcTemplate jdbc;

    OrganizationRepository(final JdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
    }

    /**
     * Returns the user's role in the organization.
     *
     * @param userId the user
     * @param organizationId the organization
     * @return the role, or empty if the user is not a member
     */
    Optional<OrganizationRole> findRole(final UUID userId, final UUID organizationId) {
        return jdbc.queryForList("SELECT role FROM memberships WHERE user_id = ? AND organization_id = ?",
                String.class, userId, organizationId).stream().findFirst().map(OrganizationRole::of);
    }

    /**
     * Returns an organization the user is a member of, with the user's role.
     *
     * @param userId the user
     * @param organizationId the organization
     * @return the organization, or empty if it does not exist or the user is not a member
     */
    Optional<MemberOrganization> find(final UUID userId, final UUID organizationId) {
        return jdbc.query("""
                SELECT o.id, o.name, m.role, o.created_at
                FROM organizations o JOIN memberships m ON m.organization_id = o.id
                WHERE m.user_id = ? AND o.id = ?
                """, MEMBER_ORGANIZATION, userId, organizationId).stream().findFirst();
    }

    /**
     * Returns the organizations the user is a member of, sorted by name (then ID), starting after an organization.
     * If {@code afterId} is not one of the user's organizations (any more), the result is empty.
     *
     * @param userId the user
     * @param afterId the last organization of the previous page, or {@code null} for the first page
     * @param limit the maximum number of organizations
     * @return the organizations
     */
    List<MemberOrganization> list(final UUID userId, final @Nullable UUID afterId, final int limit) {
        if (afterId == null) {
            return jdbc.query("""
                    SELECT o.id, o.name, m.role, o.created_at
                    FROM organizations o JOIN memberships m ON m.organization_id = o.id
                    WHERE m.user_id = ?
                    ORDER BY o.name, o.id
                    LIMIT ?
                    """, MEMBER_ORGANIZATION, userId, limit);
        }
        return jdbc.query("""
                SELECT o.id, o.name, m.role, o.created_at
                FROM organizations o JOIN memberships m ON m.organization_id = o.id
                WHERE m.user_id = ?
                  AND (o.name, o.id) > (SELECT a.name, a.id
                                        FROM organizations a JOIN memberships am ON am.organization_id = a.id
                                        WHERE am.user_id = ? AND a.id = ?)
                ORDER BY o.name, o.id
                LIMIT ?
                """, MEMBER_ORGANIZATION, userId, userId, afterId, limit);
    }

    /**
     * Creates an organization with the user as its owner.
     *
     * @param userId the owner
     * @param name the organization's name
     * @return the new organization's ID
     */
    UUID createWithOwner(final UUID userId, final String name) {
        final UUID organizationId = Objects.requireNonNull(jdbc.queryForObject(
                "INSERT INTO organizations (name) VALUES (?) RETURNING id", UUID.class, name));
        jdbc.update("INSERT INTO memberships (organization_id, user_id, role) VALUES (?, ?, ?)",
                organizationId, userId, OrganizationRole.OWNER.value());
        return organizationId;
    }

    /**
     * Locks the user's row until the transaction ends.
     *
     * @param userId the user
     */
    void lockUser(final UUID userId) {
        jdbc.queryForList("SELECT id FROM users WHERE id = ? FOR UPDATE", UUID.class, userId);
    }

    /**
     * Counts the organizations the user is an owner of.
     *
     * @param userId the user
     * @return the number of organizations
     */
    int ownedCount(final UUID userId) {
        return Objects.requireNonNull(jdbc.queryForObject(
                "SELECT count(*) FROM memberships WHERE user_id = ? AND role = 'owner'", Integer.class, userId));
    }

    private static MemberOrganization memberOrganization(final ResultSet row, final int rowNumber) throws SQLException {
        return new MemberOrganization(
                row.getObject("id", UUID.class),
                row.getString("name"),
                OrganizationRole.of(row.getString("role")),
                row.getTimestamp("created_at").toInstant());
    }

    /**
     * An organization as one of its members sees it.
     *
     * @param id the organization's ID
     * @param name the organization's name
     * @param role the member's role
     * @param createdAt when the organization was created
     */
    record MemberOrganization(UUID id, String name, OrganizationRole role, Instant createdAt) {
    }
}
