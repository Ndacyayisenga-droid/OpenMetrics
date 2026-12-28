package com.openmetrics.teams;

import com.openmetrics.organizations.OrganizationRole;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.sql.Timestamp;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

/**
 * An organization's members (PostgreSQL {@code memberships} with the members' {@code users} profiles) and its
 * invitations ({@code invitations}). Every query names the organization, so it never reaches another's members.
 */
@Repository
class TeamRepository {

    /** {@code MemberList}'s limit (contracts/openapi.yaml): no plan allows more members. */
    static final int MAX_MEMBERS = 500;

    private static final RowMapper<Member> MEMBER = TeamRepository::member;

    private static final RowMapper<Invitation> INVITATION = TeamRepository::invitation;

    private static final String MEMBER_COLUMNS = """
            SELECT u.id, u.email, u.display_name, m.role, m.created_at
            FROM memberships m JOIN users u ON u.id = m.user_id
            """;

    private static final String INVITATION_COLUMNS = """
            SELECT i.id, i.organization_id, o.name AS organization_name, i.email, i.role, i.expires_at, i.created_at,
                   coalesce(nullif(u.display_name, ''), u.email) AS invited_by
            FROM invitations i
            JOIN organizations o ON o.id = i.organization_id
            LEFT JOIN users u ON u.id = i.invited_by
            """;

    private final JdbcTemplate jdbc;

    TeamRepository(final JdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
    }

    /** Locks the organization's row, so the checks of concurrent team changes (the last owner) see each other. */
    void lock(final UUID organizationId) {
        jdbc.queryForList("SELECT id FROM organizations WHERE id = ? FOR UPDATE", UUID.class, organizationId);
    }

    /** The members, owners first, then by name and email. */
    List<Member> members(final UUID organizationId) {
        return jdbc.query(MEMBER_COLUMNS + """
                WHERE m.organization_id = ?
                ORDER BY m.role <> 'owner', lower(coalesce(nullif(u.display_name, ''), u.email)), u.email, u.id
                LIMIT ?
                """, MEMBER, organizationId, MAX_MEMBERS);
    }

    Optional<Member> member(final UUID organizationId, final UUID userId) {
        return jdbc.query(MEMBER_COLUMNS + "WHERE m.organization_id = ? AND m.user_id = ?", MEMBER,
                organizationId, userId).stream().findFirst();
    }

    int owners(final UUID organizationId) {
        return Objects.requireNonNull(jdbc.queryForObject(
                "SELECT count(*) FROM memberships WHERE organization_id = ? AND role = 'owner'", Integer.class,
                organizationId));
    }

    int memberCount(final UUID organizationId) {
        return Objects.requireNonNull(jdbc.queryForObject(
                "SELECT count(*) FROM memberships WHERE organization_id = ?", Integer.class, organizationId));
    }

    /** Whether a member's profile has the address, ignoring case. */
    boolean hasMemberWithEmail(final UUID organizationId, final String email) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM memberships m JOIN users u ON u.id = m.user_id
                               WHERE m.organization_id = ? AND lower(u.email) = ?)
                """, Boolean.class, organizationId, email));
    }

    boolean addMember(final UUID organizationId, final UUID userId, final OrganizationRole role) {
        return jdbc.update("""
                INSERT INTO memberships (organization_id, user_id, role) VALUES (?, ?, ?)
                ON CONFLICT (organization_id, user_id) DO NOTHING
                """, organizationId, userId, role.value()) == 1;
    }

    boolean changeRole(final UUID organizationId, final UUID userId, final OrganizationRole role) {
        return jdbc.update("UPDATE memberships SET role = ? WHERE organization_id = ? AND user_id = ?",
                role.value(), organizationId, userId) == 1;
    }

    boolean removeMember(final UUID organizationId, final UUID userId) {
        return jdbc.update("DELETE FROM memberships WHERE organization_id = ? AND user_id = ?",
                organizationId, userId) == 1;
    }

    /** The organization's name, two-factor setting and creation time, for the organization a user joined. */
    Optional<OrganizationRow> organization(final UUID organizationId) {
        return jdbc.query("SELECT id, name, require_mfa, created_at FROM organizations WHERE id = ?",
                (row, number) -> new OrganizationRow(row.getObject("id", UUID.class), row.getString("name"),
                        row.getBoolean("require_mfa"), row.getTimestamp("created_at").toInstant()), organizationId)
                .stream().findFirst();
    }

    /** The open (neither accepted nor revoked) invitations, newest first. */
    List<Invitation> openInvitations(final UUID organizationId) {
        return jdbc.query(INVITATION_COLUMNS + """
                WHERE i.organization_id = ? AND i.accepted_at IS NULL AND i.revoked_at IS NULL
                ORDER BY i.created_at DESC, i.id DESC
                """, INVITATION, organizationId);
    }

    int openInvitationCount(final UUID organizationId) {
        return Objects.requireNonNull(jdbc.queryForObject("""
                SELECT count(*) FROM invitations
                WHERE organization_id = ? AND accepted_at IS NULL AND revoked_at IS NULL
                """, Integer.class, organizationId));
    }

    Optional<Invitation> openInvitation(final UUID organizationId, final UUID invitationId) {
        return jdbc.query(INVITATION_COLUMNS + """
                WHERE i.organization_id = ? AND i.id = ? AND i.accepted_at IS NULL AND i.revoked_at IS NULL
                """, INVITATION, organizationId, invitationId).stream().findFirst();
    }

    Optional<Invitation> openInvitationTo(final UUID organizationId, final String email) {
        return jdbc.query(INVITATION_COLUMNS + """
                WHERE i.organization_id = ? AND i.email = ? AND i.accepted_at IS NULL AND i.revoked_at IS NULL
                """, INVITATION, organizationId, email).stream().findFirst();
    }

    /** The open invitation with the token's hash, locked until the transaction ends. */
    Optional<Invitation> openInvitationWithToken(final byte[] tokenHash) {
        return jdbc.query(INVITATION_COLUMNS + """
                WHERE i.token_hash = ? AND i.accepted_at IS NULL AND i.revoked_at IS NULL
                FOR UPDATE OF i
                """, INVITATION, (Object) tokenHash).stream().findFirst();
    }

    UUID insertInvitation(final UUID organizationId, final String email, final OrganizationRole role,
            final byte[] tokenHash, final UUID invitedBy, final Instant expiresAt) {
        return Objects.requireNonNull(jdbc.queryForObject("""
                INSERT INTO invitations (organization_id, email, role, token_hash, invited_by, expires_at)
                VALUES (?, ?, ?, ?, ?, ?) RETURNING id
                """, UUID.class, organizationId, email, role.value(), tokenHash, invitedBy, Timestamp.from(expiresAt)));
    }

    /** Gives an open invitation a new token and expiry, and its resender as the inviter. */
    boolean renewInvitation(final UUID invitationId, final byte[] tokenHash, final UUID invitedBy,
            final Instant expiresAt) {
        return jdbc.update("""
                UPDATE invitations SET token_hash = ?, invited_by = ?, expires_at = ?
                WHERE id = ? AND accepted_at IS NULL AND revoked_at IS NULL
                """, tokenHash, invitedBy, Timestamp.from(expiresAt), invitationId) == 1;
    }

    boolean revokeInvitation(final UUID organizationId, final UUID invitationId, final Instant now) {
        return jdbc.update("""
                UPDATE invitations SET revoked_at = ?
                WHERE organization_id = ? AND id = ? AND accepted_at IS NULL AND revoked_at IS NULL
                """, Timestamp.from(now), organizationId, invitationId) == 1;
    }

    boolean acceptInvitation(final UUID invitationId, final UUID userId, final Instant now) {
        return jdbc.update("""
                UPDATE invitations SET accepted_at = ?, accepted_by = ?
                WHERE id = ? AND accepted_at IS NULL AND revoked_at IS NULL
                """, Timestamp.from(now), userId, invitationId) == 1;
    }

    /** Deletes invitations that were accepted, revoked or expired before the time; returns how many. */
    int deleteEnded(final Instant before) {
        return jdbc.update("""
                DELETE FROM invitations
                WHERE accepted_at < ? OR revoked_at < ? OR (accepted_at IS NULL AND revoked_at IS NULL AND expires_at < ?)
                """, Timestamp.from(before), Timestamp.from(before), Timestamp.from(before));
    }

    private static Member member(final ResultSet row, final int number) throws SQLException {
        return new Member(row.getObject("id", UUID.class), row.getString("email"), row.getString("display_name"),
                OrganizationRole.of(row.getString("role")), row.getTimestamp("created_at").toInstant());
    }

    private static Invitation invitation(final ResultSet row, final int number) throws SQLException {
        return new Invitation(row.getObject("id", UUID.class), row.getObject("organization_id", UUID.class),
                row.getString("organization_name"), row.getString("email"), OrganizationRole.of(row.getString("role")),
                row.getString("invited_by"), row.getTimestamp("expires_at").toInstant(),
                row.getTimestamp("created_at").toInstant());
    }

    /**
     * A member of an organization.
     *
     * @param userId the member's user ID
     * @param email the member's email
     * @param displayName the member's name, or {@code null}
     * @param role the member's role
     * @param joinedAt when they became a member
     */
    record Member(UUID userId, String email, @Nullable String displayName, OrganizationRole role, Instant joinedAt) {
    }

    /**
     * The language tag an invitation is written in: the invitee's if they have an account, else the inviter's.
     *
     * @param email the invitee's address
     * @param inviterId the member who sends it
     * @return the tag, or null if neither is known
     */
    @Nullable String invitationLocale(final String email, final UUID inviterId) {
        final List<String> locales = jdbc.queryForList("""
                SELECT coalesce((SELECT locale FROM users WHERE lower(email) = lower(?) ORDER BY id LIMIT 1),
                                (SELECT locale FROM users WHERE id = ?))
                """, String.class, email, inviterId);
        return locales.isEmpty() ? null : locales.get(0);
    }

    /**
     * An invitation with the names a reader needs.
     *
     * @param id the invitation's ID
     * @param organizationId its organization
     * @param organizationName its organization's name
     * @param email the invited address
     * @param role the invited role
     * @param invitedBy the inviter's name or email, or {@code null} if their account was deleted
     * @param expiresAt when the link stops working
     * @param createdAt when it was created
     */
    record Invitation(UUID id, UUID organizationId, String organizationName, String email, OrganizationRole role,
            @Nullable String invitedBy, Instant expiresAt, Instant createdAt) {

        boolean expired(final Instant now) {
            return !expiresAt.isAfter(now);
        }
    }

    /**
     * An organization.
     *
     * @param id its ID
     * @param name its name
     * @param requireMfa whether it requires two-factor authentication
     * @param createdAt when it was created
     */
    record OrganizationRow(UUID id, String name, boolean requireMfa, Instant createdAt) {
    }
}
