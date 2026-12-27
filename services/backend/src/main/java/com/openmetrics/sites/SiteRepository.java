package com.openmetrics.sites;

import com.openmetrics.sites.trackingkeys.ValidationMode;
import com.openmetrics.sites.trackingkeys.LocationPrecision;
import java.sql.PreparedStatement;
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

    static final String PRODUCTION = "production";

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
        return withDetails(jdbc.query("""
                SELECT id, organization_id, name, timezone, reporting_currency, personal_data_guard, retention_months, location_precision,
                       created_at, updated_at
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
            return withDetails(jdbc.query("""
                    SELECT id, organization_id, name, timezone, reporting_currency, personal_data_guard, retention_months, location_precision,
                       created_at, updated_at
                    FROM sites WHERE organization_id = ? AND status = 'active'
                    ORDER BY lower(name), id
                    LIMIT ?
                    """, SiteRepository::site, organizationId, limit));
        }
        return withDetails(jdbc.query("""
                SELECT id, organization_id, name, timezone, reporting_currency, personal_data_guard, retention_months, location_precision,
                       created_at, updated_at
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
     * @param reportingCurrency the ISO 4217 code revenue is reported in
     * @param hostnames lowercase hostnames, none in use in the organization
     * @param trackingKey the new tracking key
     * @return the new site's ID
     */
    UUID create(final UUID organizationId, final String name, final String timezone, final String reportingCurrency,
            final List<String> hostnames, final String trackingKey) {
        final UUID siteId = Objects.requireNonNull(jdbc.queryForObject(
                "INSERT INTO sites (organization_id, name, timezone, reporting_currency) VALUES (?, ?, ?, ?) RETURNING id",
                UUID.class, organizationId, name, timezone, reportingCurrency));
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
     * The privacy settings of an active site, as stored.
     *
     * @param siteId the site
     * @return the path patterns and the IP ranges in canonical notation, in the order they were sent, whether the
     *     site honours Do-Not-Track, and its location precision
     */
    StoredPrivacy privacy(final UUID siteId) {
        return jdbc.queryForObject("""
                SELECT excluded_paths, excluded_ip_ranges, respect_dnt, location_precision FROM sites WHERE id = ?
                """, (row, number) -> new StoredPrivacy(
                        List.of((String[]) row.getArray("excluded_paths").getArray()),
                        List.of((String[]) row.getArray("excluded_ip_ranges").getArray()),
                        row.getBoolean("respect_dnt"),
                        LocationPrecision.fromApiName(row.getString("location_precision"))), siteId);
    }

    /**
     * Replaces the privacy settings of a site. A locked site is expected ({@link #lock}).
     *
     * @param siteId the site
     * @param privacy the new settings
     */
    void updatePrivacy(final UUID siteId, final StoredPrivacy privacy) {
        jdbc.update(connection -> {
            final PreparedStatement statement = connection.prepareStatement("""
                    UPDATE sites SET excluded_paths = ?, excluded_ip_ranges = ?, respect_dnt = ?, location_precision = ?
                    WHERE id = ?
                    """);
            statement.setArray(1, connection.createArrayOf("text", privacy.paths().toArray()));
            statement.setArray(2, connection.createArrayOf("text", privacy.ranges().toArray()));
            statement.setBoolean(3, privacy.respectDnt());
            statement.setString(4, privacy.locationPrecision().apiName());
            statement.setObject(5, siteId);
            return statement;
        });
    }

    /**
     * A site's privacy settings as stored.
     *
     * @param paths the excluded path patterns as written
     * @param ranges the excluded IP ranges in canonical CIDR notation
     * @param respectDnt whether ingest drops requests with Do-Not-Track or Global Privacy Control
     * @param locationPrecision how precisely ingest stores visitors' locations
     */
    record StoredPrivacy(List<String> paths, List<String> ranges, boolean respectDnt,
            LocationPrecision locationPrecision) {

        StoredPrivacy {
            paths = List.copyOf(paths);
            ranges = List.copyOf(ranges);
            Objects.requireNonNull(locationPrecision, "locationPrecision must not be null");
        }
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
     * Changes a site's settings. A locked site is expected ({@link #lock}).
     *
     * @param siteId the site
     * @param name the new name
     * @param timezone the new timezone
     * @param reportingCurrency the new reporting currency
     * @param personalDataGuard the new personal-data guard, {@code warn} or {@code block}
     * @param retentionMonths the new retention period in months: 1, 3, 6, 12 or 24
     * @return when the change took effect (the site's new {@code updated_at})
     */
    Instant update(final UUID siteId, final String name, final String timezone, final String reportingCurrency,
            final String personalDataGuard, final int retentionMonths) {
        return Objects.requireNonNull(jdbc.queryForObject("""
                UPDATE sites SET name = ?, timezone = ?, reporting_currency = ?, personal_data_guard = ?,
                       retention_months = ?
                WHERE id = ? RETURNING updated_at
                """, (row, rowNumber) -> row.getTimestamp("updated_at").toInstant(), name, timezone,
                reportingCurrency, personalDataGuard, retentionMonths, siteId));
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
     * Returns the names of a site's environments.
     *
     * @param siteId the site
     * @return the names, sorted
     */
    List<String> environments(final UUID siteId) {
        return jdbc.queryForList("SELECT name FROM environments WHERE site_id = ? ORDER BY name", String.class, siteId);
    }

    /**
     * Returns a site's environments with their validation modes, sorted by name.
     *
     * @param siteId the site
     * @return the environments; empty if the site does not exist
     */
    List<StoredEnvironment> environmentDetails(final UUID siteId) {
        return jdbc.query("SELECT name, validation_mode, created_at FROM environments WHERE site_id = ? ORDER BY name",
                SiteRepository::environment, siteId);
    }

    /**
     * Sets an environment's validation mode. A locked site is expected ({@link #lock}).
     *
     * @param siteId the site
     * @param name the environment's name
     * @param mode the new mode
     * @return the changed environment, or empty if the site has no environment with this name
     */
    Optional<StoredEnvironment> setValidationMode(final UUID siteId, final String name, final ValidationMode mode) {
        final List<StoredEnvironment> changed = jdbc.query("""
                UPDATE environments SET validation_mode = ? WHERE site_id = ? AND name = ?
                RETURNING name, validation_mode, created_at
                """, SiteRepository::environment, mode.apiName(), siteId, name);
        if (!changed.isEmpty()) {
            touch(siteId);
        }
        return changed.stream().findFirst();
    }

    /**
     * Deletes an environment with its tracking keys and observed names and properties (foreign keys with
     * {@code ON DELETE CASCADE}). A locked site is expected ({@link #lock}).
     *
     * @param siteId the site
     * @param name the environment's name
     * @return whether the site had the environment
     */
    boolean deleteEnvironment(final UUID siteId, final String name) {
        final boolean deleted = jdbc.update("DELETE FROM environments WHERE site_id = ? AND name = ?", siteId, name) > 0;
        if (deleted) {
            touch(siteId);
        }
        return deleted;
    }

    private static StoredEnvironment environment(final ResultSet row, final int rowNumber) throws SQLException {
        return new StoredEnvironment(row.getString("name"), ValidationMode.fromApiName(row.getString("validation_mode")),
                row.getTimestamp("created_at").toInstant());
    }

    /**
     * Adds an environment with its tracking key. A locked site is expected ({@link #lock}).
     *
     * @param siteId the site
     * @param name the environment's name, not yet used by the site
     * @param trackingKey the new environment's tracking key
     * @return the new environment's key
     * @throws org.springframework.dao.DuplicateKeyException if the site already has an environment with this name
     */
    StoredTrackingKey addEnvironment(final UUID siteId, final String name, final String trackingKey) {
        final UUID environmentId = Objects.requireNonNull(jdbc.queryForObject(
                "INSERT INTO environments (site_id, name) VALUES (?, ?) RETURNING id", UUID.class, siteId, name));
        jdbc.update("INSERT INTO tracking_keys (environment_id, key) VALUES (?, ?)", environmentId, trackingKey);
        touch(siteId);
        return trackingKeys(siteId).stream().filter(key -> key.environment().equals(name)).findFirst().orElseThrow();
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

    /** Adds their hostnames and environments to the sites. */
    private List<StoredSite> withDetails(final List<StoredSite> sites) {
        if (sites.isEmpty()) {
            return sites;
        }
        final Map<UUID, List<String>> hostnames = new LinkedHashMap<>();
        final Map<UUID, List<String>> environments = new LinkedHashMap<>();
        sites.forEach(site -> {
            hostnames.put(site.id(), new ArrayList<>());
            environments.put(site.id(), new ArrayList<>());
        });
        named.query("SELECT site_id, hostname FROM site_hostnames WHERE site_id IN (:sites) ORDER BY hostname",
                Map.of("sites", hostnames.keySet()),
                (ResultSet row) -> {
                    hostnames.get(row.getObject("site_id", UUID.class)).add(row.getString("hostname"));
                });
        named.query("SELECT site_id, name FROM environments WHERE site_id IN (:sites) ORDER BY name",
                Map.of("sites", environments.keySet()),
                (ResultSet row) -> {
                    environments.get(row.getObject("site_id", UUID.class)).add(row.getString("name"));
                });
        return sites.stream()
                .map(site -> site.withDetails(hostnames.get(site.id()), environments.get(site.id())))
                .toList();
    }

    private static StoredSite site(final ResultSet row, final int rowNumber) throws SQLException {
        return new StoredSite(
                row.getObject("id", UUID.class),
                row.getObject("organization_id", UUID.class),
                row.getString("name"),
                row.getString("timezone"),
                row.getString("reporting_currency"),
                row.getString("personal_data_guard"),
                row.getInt("retention_months"),
                row.getString("location_precision"),
                List.of(),
                List.of(),
                row.getTimestamp("created_at").toInstant(),
                row.getTimestamp("updated_at").toInstant());
    }

    /**
     * A site with its hostnames and environments.
     *
     * @param id the site's ID
     * @param organizationId the organization
     * @param name the name
     * @param timezone the IANA timezone
     * @param reportingCurrency the ISO 4217 code revenue is reported in
     * @param personalDataGuard {@code warn} or {@code block}
     * @param retentionMonths how many months of data are kept
     * @param hostnames the allowed hostnames, sorted
     * @param environments the names of the site's environments, sorted
     * @param createdAt when the site was created
     * @param updatedAt when the site or its hostnames last changed
     */
    record StoredSite(UUID id, UUID organizationId, String name, String timezone, String reportingCurrency,
            String personalDataGuard, int retentionMonths, String locationPrecision, List<String> hostnames,
            List<String> environments, Instant createdAt, Instant updatedAt) {

        StoredSite {
            hostnames = List.copyOf(hostnames);
            environments = List.copyOf(environments);
        }

        StoredSite withDetails(final List<String> newHostnames, final List<String> newEnvironments) {
            return new StoredSite(id, organizationId, name, timezone, reportingCurrency, personalDataGuard,
                    retentionMonths, locationPrecision, newHostnames, newEnvironments, createdAt, updatedAt);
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
     * An environment of a site.
     *
     * @param name the environment's name
     * @param validationMode how its events are checked against the site's event schemas
     * @param createdAt when it was added
     */
    record StoredEnvironment(String name, ValidationMode validationMode, Instant createdAt) {

        StoredEnvironment {
            Objects.requireNonNull(name, "name must not be null");
            Objects.requireNonNull(validationMode, "validationMode must not be null");
            Objects.requireNonNull(createdAt, "createdAt must not be null");
        }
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
