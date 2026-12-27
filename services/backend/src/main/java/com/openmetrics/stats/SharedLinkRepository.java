package com.openmetrics.stats;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Shared dashboard links in PostgreSQL ({@code shared_links}, V40). The Management API's reads and writes name the
 * site, which the caller has authorized, so a link of another site is never found; the public operations find a link
 * by the hash of its token alone, and only while it has not expired.
 */
@Repository
@OnlyInRoles(Role.APP)
class SharedLinkRepository {

    private static final String COLUMNS = "l.id, l.site_id, l.name, l.sections, l.password_hash, l.expires_at,"
            + " l.last_viewed_at, l.created_at";

    private final JdbcTemplate jdbc;

    SharedLinkRepository(final JdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
    }

    /**
     * A shared link as stored.
     *
     * @param id the link
     * @param siteId its site
     * @param name what it is for
     * @param sections the views it shows, in their API names
     * @param passwordHash the hash of its password, or {@code null} for none
     * @param expiresAt when it stops working, or {@code null} for never
     * @param lastViewedAt when its numbers were last read, or {@code null}
     * @param createdAt when it was created
     */
    record StoredLink(UUID id, UUID siteId, String name, List<String> sections, @Nullable String passwordHash,
            @Nullable Instant expiresAt, @Nullable Instant lastViewedAt, Instant createdAt) {

        StoredLink {
            sections = List.copyOf(sections);
        }

        /** Does not show the password hash. */
        @Override
        public String toString() {
            return "StoredLink[id=" + id + ", siteId=" + siteId + ", name=" + name + ", sections=" + sections
                    + ", passwordProtected=" + (passwordHash != null) + ", expiresAt=" + expiresAt + "]";
        }
    }

    /**
     * Returns the site's links, newest first.
     *
     * @param siteId the site
     * @return the links
     */
    List<StoredLink> list(final UUID siteId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM shared_links l WHERE l.site_id = ?"
                + " ORDER BY l.created_at DESC, l.id DESC", SharedLinkRepository::link, siteId);
    }

    /**
     * Returns a link of the site.
     *
     * @param siteId the site
     * @param linkId the link
     * @return the link, or empty
     */
    Optional<StoredLink> find(final UUID siteId, final UUID linkId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM shared_links l WHERE l.site_id = ? AND l.id = ?",
                SharedLinkRepository::link, siteId, linkId).stream().findFirst();
    }

    /**
     * Returns the link of a token's hash that has not expired, with its site's name and organization, if the site is
     * still active.
     *
     * @param tokenHash the SHA-256 hash of the token
     * @param now the current time
     * @return the link, or empty
     */
    Optional<OpenLink> open(final byte[] tokenHash, final Instant now) {
        return jdbc.query("SELECT " + COLUMNS + ", s.name AS site_name, s.organization_id"
                + " FROM shared_links l JOIN sites s ON s.id = l.site_id"
                + " WHERE l.token_hash = ? AND (l.expires_at IS NULL OR l.expires_at > ?) AND s.status = 'active'",
                (row, number) -> new OpenLink(link(row, number), row.getString("site_name"),
                        row.getObject("organization_id", UUID.class)),
                tokenHash, Timestamp.from(now)).stream().findFirst();
    }

    /**
     * A link opened with its token.
     *
     * @param link the link
     * @param siteName its site's name
     * @param organizationId its site's organization
     */
    record OpenLink(StoredLink link, String siteName, UUID organizationId) {
    }

    /**
     * Locks the site's links for the rest of the transaction, so concurrent writes count them one after another.
     *
     * @param siteId the site
     */
    void lock(final UUID siteId) {
        jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", row -> { }, "shared_links:" + siteId);
    }

    /**
     * Counts the site's links.
     *
     * @param siteId the site
     * @return the number of links
     */
    int count(final UUID siteId) {
        return Objects.requireNonNull(jdbc.queryForObject("SELECT count(*) FROM shared_links WHERE site_id = ?",
                Integer.class, siteId));
    }

    /**
     * Saves a link.
     *
     * @return the link's ID
     */
    UUID create(final UUID siteId, final String name, final byte[] tokenHash, final List<String> sections,
            final @Nullable String passwordHash, final @Nullable Instant expiresAt, final UUID createdBy) {
        return Objects.requireNonNull(jdbc.queryForObject("""
                INSERT INTO shared_links (site_id, name, token_hash, sections, password_hash, expires_at, created_by)
                VALUES (?, ?, ?, ?::text[], ?, ?, ?) RETURNING id
                """, UUID.class, siteId, name, tokenHash, sections.toArray(String[]::new), passwordHash,
                expiresAt == null ? null : Timestamp.from(expiresAt), createdBy));
    }

    /**
     * Deletes a link of the site.
     *
     * @return whether the site had the link
     */
    boolean delete(final UUID siteId, final UUID linkId) {
        return jdbc.update("DELETE FROM shared_links WHERE site_id = ? AND id = ?", siteId, linkId) > 0;
    }

    /**
     * Notes that a link's numbers were read, at most once a minute per link.
     *
     * @param linkId the link
     * @param now the current time
     */
    void viewed(final UUID linkId, final Instant now) {
        jdbc.update("""
                UPDATE shared_links SET last_viewed_at = date_trunc('minute', ?::timestamptz)
                WHERE id = ? AND (last_viewed_at IS NULL OR last_viewed_at < date_trunc('minute', ?::timestamptz))
                """, Timestamp.from(now), linkId, Timestamp.from(now));
    }

    private static StoredLink link(final ResultSet row, final int number) throws SQLException {
        final Array sections = row.getArray("sections");
        final Timestamp expiresAt = row.getTimestamp("expires_at");
        final Timestamp lastViewedAt = row.getTimestamp("last_viewed_at");
        return new StoredLink(row.getObject("id", UUID.class), row.getObject("site_id", UUID.class),
                row.getString("name"), Arrays.asList((String[]) sections.getArray()), row.getString("password_hash"),
                expiresAt == null ? null : expiresAt.toInstant(),
                lastViewedAt == null ? null : lastViewedAt.toInstant(),
                row.getTimestamp("created_at").toInstant());
    }
}
