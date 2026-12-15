package com.openelements.openmetrics.sites;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Sites, their hostnames, environments and tracking keys in PostgreSQL ({@code sites}, {@code site_hostnames},
 * {@code environments}, {@code tracking_keys}). Reads and writes take the organization ID from the authorization
 * result and see only active sites: a site being deleted is gone for the API.
 */
@Repository
class SiteRepository {

    private static final String PRODUCTION = "production";

    private static final RowMapper<StoredHostname> HOSTNAME = (row, rowNumber) ->
            new StoredHostname(row.getString("hostname"), row.getTimestamp("created_at").toInstant());

    private final JdbcTemplate jdbc;

    private final NamedParameterJdbcTemplate named;

    SiteRepository(final JdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
        this.named = new NamedParameterJdbcTemplate(jdbc);
    }

    /**
     * Returns the organization of an active site.
     *
     * @param siteId the site
     * @return the organization, or empty if the site does not exist or is being deleted
     */
    Optional<UUID> findOrganization(final UUID siteId) {
        return jdbc.queryForList("SELECT organization_id FROM sites WHERE id = ? AND status = 'active'", UUID.class,
                siteId).stream().findFirst();
    }

    /**
     * Returns an active site of the organization.
     *
     * @param organizationId the organization
     * @param siteId the site
     * @return the site, or empty
     */
    Optional<StoredSite> find(final UUID organizationId, final UUID siteId) {
        return withHostnames(jdbc.query("""
                SELECT id, organization_id, name, timezone, created_at, updated_at
                FROM sites WHERE id = ? AND organization_id = ? AND status = 'active'
                """, SiteRepository::site, siteId, organizationId)).stream().findFirst();
    }

    /**
     * Returns the organization's active sites, sorted by name case-insensitively (then ID), starting after a site.
     * If {@code afterId} is not an active site of the organization (any more), the result is empty.
     *
     * @param organizationId the organization
     * @param afterId the last site of the previous page, or {@code null} for the first page
     * @param limit the maximum number of sites
     * @return the sites
     */
    List<StoredSite> list(final UUID organizationId, final @Nullable UUID afterId, final int limit) {
        if (afterId == null) {
            return withHostnames(jdbc.query("""
                    SELECT id, organization_id, name, timezone, created_at, updated_at
                    FROM sites WHERE organization_id = ? AND status = 'active'
                    ORDER BY lower(name), id
                    LIMIT ?
                    """, SiteRepository::site, organizationId, limit));
        }
        return withHostnames(jdbc.query("""
                SELECT id, organization_id, name, timezone, created_at, updated_at
                FROM sites
                WHERE organization_id = ? AND status = 'active'
                  AND (lower(name), id) > (SELECT lower(a.name), a.id FROM sites a
                                           WHERE a.id = ? AND a.organization_id = ? AND a.status = 'active')
                ORDER BY lower(name), id
                LIMIT ?
                """, SiteRepository::site, organizationId, afterId, organizationId, limit));
    }

    /**
     * Returns those of the hostnames that are already allowed for a site of the organization.
     *
     * @param organizationId the organization
     * @param hostnames lowercase hostnames
     * @return the hostnames in use, sorted
     */
    List<String> hostnamesInUse(final UUID organizationId, final Collection<String> hostnames) {
        return named.queryForList("""
                SELECT hostname FROM site_hostnames
                WHERE organization_id = :organization AND hostname IN (:hostnames)
                ORDER BY hostname
                """, Map.of("organization", organizationId, "hostnames", hostnames), String.class);
    }

    /**
     * Creates a site with its hostnames, its {@code production} environment and that environment's tracking key.
     *
     * @param organizationId the organization
     * @param name the name
     * @param timezone the IANA timezone
     * @param hostnames lowercase hostnames, none in use in the organization
     * @param trackingKey the new tracking key
     * @return the new site's ID
     */
    UUID create(final UUID organizationId, final String name, final String timezone, final List<String> hostnames,
            final String trackingKey) {
        final UUID siteId = Objects.requireNonNull(jdbc.queryForObject(
                "INSERT INTO sites (organization_id, name, timezone) VALUES (?, ?, ?) RETURNING id", UUID.class,
                organizationId, name, timezone));
        for (final String hostname : hostnames) {
            jdbc.update("INSERT INTO site_hostnames (site_id, organization_id, hostname) VALUES (?, ?, ?)",
                    siteId, organizationId, hostname);
        }
        final UUID environmentId = Objects.requireNonNull(jdbc.queryForObject(
                "INSERT INTO environments (site_id, name) VALUES (?, ?) RETURNING id", UUID.class, siteId, PRODUCTION));
        jdbc.update("INSERT INTO tracking_keys (environment_id, key) VALUES (?, ?)", environmentId, trackingKey);
        return siteId;
    }

    /**
     * Locks an active site for the rest of the transaction, so concurrent changes of the site wait for each other.
     *
     * @param organizationId the organization
     * @param siteId the site
     * @return whether the site is an active site of the organization
     */
    boolean lock(final UUID organizationId, final UUID siteId) {
        return !jdbc.queryForList("""
                SELECT id FROM sites WHERE id = ? AND organization_id = ? AND status = 'active' FOR UPDATE
                """, UUID.class, siteId, organizationId).isEmpty();
    }

    /**
     * Changes a site's name and timezone. A locked site is expected ({@link #lock}).
     *
     * @param siteId the site
     * @param name the new name
     * @param timezone the new timezone
     * @return when the change took effect (the site's new {@code updated_at})
     */
    Instant update(final UUID siteId, final String name, final String timezone) {
        return Objects.requireNonNull(jdbc.queryForObject(
                "UPDATE sites SET name = ?, timezone = ? WHERE id = ? RETURNING updated_at",
                (row, rowNumber) -> row.getTimestamp("updated_at").toInstant(), name, timezone, siteId));
    }

    /**
     * Returns a site's hostnames, sorted.
     *
     * @param siteId the site
     * @return the hostnames
     */
    List<StoredHostname> hostnames(final UUID siteId) {
        return jdbc.query("SELECT hostname, created_at FROM site_hostnames WHERE site_id = ? ORDER BY hostname",
                HOSTNAME, siteId);
    }

    /**
     * Allows a hostname for a site and marks the site as updated. A locked site is expected ({@link #lock}).
     *
     * @param organizationId the site's organization
     * @param siteId the site
     * @param hostname a lowercase hostname, not in use in the organization
     * @return the added hostname
     */
    StoredHostname addHostname(final UUID organizationId, final UUID siteId, final String hostname) {
        touch(siteId);
        return Objects.requireNonNull(jdbc.queryForObject("""
                INSERT INTO site_hostnames (site_id, organization_id, hostname) VALUES (?, ?, ?)
                RETURNING hostname, created_at
                """, HOSTNAME, siteId, organizationId, hostname));
    }

    /**
     * Stops allowing a hostname for a site and marks the site as updated. A locked site is expected.
     *
     * @param siteId the site
     * @param hostname a lowercase hostname the site allows
     */
    void removeHostname(final UUID siteId, final String hostname) {
        touch(siteId);
        jdbc.update("DELETE FROM site_hostnames WHERE site_id = ? AND hostname = ?", siteId, hostname);
    }

    /**
     * Hides a site from the API at once: marks it as being deleted, frees its hostnames for other sites and disables
     * its tracking keys. The deletion job deletes the rest. A locked site is expected.
     *
     * @param siteId the site
     */
    void markDeleting(final UUID siteId) {
        jdbc.update("UPDATE sites SET status = 'deleting' WHERE id = ?", siteId);
        jdbc.update("DELETE FROM site_hostnames WHERE site_id = ?", siteId);
        jdbc.update("""
                UPDATE tracking_keys SET expires_at = now()
                WHERE environment_id IN (SELECT id FROM environments WHERE site_id = ?)
                  AND (expires_at IS NULL OR expires_at > now())
                """, siteId);
    }

    /**
     * Returns the current tracking key of each of a site's environments, with the previous key while it still works.
     *
     * @param siteId the site
     * @return the keys, sorted by environment
     */
    List<StoredTrackingKey> trackingKeys(final UUID siteId) {
        return jdbc.query("""
                SELECT e.name AS environment, k.key, k.created_at, p.key AS previous_key, p.expires_at AS previous_expires_at
                FROM environments e
                JOIN tracking_keys k ON k.environment_id = e.id AND k.expires_at IS NULL
                LEFT JOIN LATERAL (SELECT key, expires_at FROM tracking_keys
                                   WHERE environment_id = e.id AND expires_at > now()
                                   ORDER BY expires_at DESC LIMIT 1) p ON true
                WHERE e.site_id = ?
                ORDER BY e.name
                """, SiteRepository::trackingKey, siteId);
    }

    /**
     * Replaces an environment's current tracking key. The previous key keeps working for the grace period; a key
     * still in an earlier grace period stops working at once, so only one previous key exists. A locked site is
     * expected ({@link #lock}).
     *
     * @param siteId the site
     * @param environment the environment's name
     * @param newKey the new key
     * @param graceHours hours the previous key keeps working; 0 disables it at once
     * @return the environment's keys after the rotation, or empty if the site has no such environment
     */
    Optional<StoredTrackingKey> rotateTrackingKey(final UUID siteId, final String environment, final String newKey,
            final int graceHours) {
        final Optional<UUID> environmentId = jdbc.queryForList(
                "SELECT id FROM environments WHERE site_id = ? AND name = ?", UUID.class, siteId, environment)
                .stream().findFirst();
        environmentId.ifPresent(id -> {
            jdbc.update("UPDATE tracking_keys SET expires_at = now() WHERE environment_id = ? AND expires_at > now()", id);
            jdbc.update("""
                    UPDATE tracking_keys SET expires_at = now() + make_interval(hours => ?)
                    WHERE environment_id = ? AND expires_at IS NULL
                    """, graceHours, id);
            jdbc.update("INSERT INTO tracking_keys (environment_id, key) VALUES (?, ?)", id, newKey);
        });
        return environmentId.flatMap(id -> trackingKeys(siteId).stream()
                .filter(key -> key.environment().equals(environment)).findFirst());
    }

    private void touch(final UUID siteId) {
        jdbc.update("UPDATE sites SET updated_at = now() WHERE id = ?", siteId);
    }

    private List<StoredSite> withHostnames(final List<StoredSite> sites) {
        if (sites.isEmpty()) {
            return sites;
        }
        final Map<UUID, List<String>> hostnames = new LinkedHashMap<>();
        sites.forEach(site -> hostnames.put(site.id(), new ArrayList<>()));
        named.query("SELECT site_id, hostname FROM site_hostnames WHERE site_id IN (:sites) ORDER BY hostname",
                Map.of("sites", hostnames.keySet()),
                (ResultSet row) -> {
                    hostnames.get(row.getObject("site_id", UUID.class)).add(row.getString("hostname"));
                });
        return sites.stream().map(site -> site.withHostnames(hostnames.get(site.id()))).toList();
    }

    private static StoredSite site(final ResultSet row, final int rowNumber) throws SQLException {
        return new StoredSite(
                row.getObject("id", UUID.class),
                row.getObject("organization_id", UUID.class),
                row.getString("name"),
                row.getString("timezone"),
                List.of(),
                row.getTimestamp("created_at").toInstant(),
                row.getTimestamp("updated_at").toInstant());
    }

    /**
     * A site with its hostnames.
     *
     * @param id the site's ID
     * @param organizationId the organization
     * @param name the name
     * @param timezone the IANA timezone
     * @param hostnames the allowed hostnames, sorted
     * @param createdAt when the site was created
     * @param updatedAt when the site or its hostnames last changed
     */
    record StoredSite(UUID id, UUID organizationId, String name, String timezone, List<String> hostnames,
            Instant createdAt, Instant updatedAt) {

        StoredSite {
            hostnames = List.copyOf(hostnames);
        }

        StoredSite withHostnames(final List<String> newHostnames) {
            return new StoredSite(id, organizationId, name, timezone, newHostnames, createdAt, updatedAt);
        }
    }

    private static StoredTrackingKey trackingKey(final ResultSet row, final int rowNumber) throws SQLException {
        final String previousKey = row.getString("previous_key");
        return new StoredTrackingKey(
                row.getString("environment"),
                row.getString("key"),
                row.getTimestamp("created_at").toInstant(),
                previousKey == null ? null : new PreviousTrackingKey(previousKey,
                        row.getTimestamp("previous_expires_at").toInstant()));
    }

    /**
     * An environment's current tracking key.
     *
     * @param environment the environment's name
     * @param key the current key
     * @param createdAt when it was issued
     * @param previousKey the key it replaced, while that still works; otherwise {@code null}
     */
    record StoredTrackingKey(String environment, String key, Instant createdAt, @Nullable PreviousTrackingKey previousKey) {
    }

    /**
     * A replaced tracking key in its grace period.
     *
     * @param key the key
     * @param expiresAt when it stops working
     */
    record PreviousTrackingKey(String key, Instant expiresAt) {
    }

    /**
     * An allowed hostname.
     *
     * @param hostname the lowercase hostname
     * @param createdAt when it was allowed
     */
    record StoredHostname(String hostname, Instant createdAt) {
    }
}
