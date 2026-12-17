package com.openmetrics.ingest;

import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * A site with one hostname and a production tracking key, written straight to PostgreSQL for the ingest tests, so
 * they need no signed-in user. Each site has its own organization, deleted with {@link #delete}.
 *
 * @param organization the site's organization
 * @param site the site
 * @param key the tracking key of its production environment
 */
record TestSite(UUID organization, UUID site, String key) {

    /**
     * Creates a site.
     *
     * @param jdbc the database
     * @param hostname the site's allowed hostname
     * @return the site
     */
    static TestSite create(final JdbcTemplate jdbc, final String hostname) {
        Objects.requireNonNull(jdbc, "jdbc must not be null");
        final UUID organization = jdbc.queryForObject(
                "INSERT INTO organizations (name) VALUES ('Ingest tests') RETURNING id", UUID.class);
        final UUID site = jdbc.queryForObject("INSERT INTO sites (organization_id, name, timezone) "
                + "VALUES (?, 'Shop', 'Europe/Berlin') RETURNING id", UUID.class, organization);
        jdbc.update("INSERT INTO site_hostnames (site_id, organization_id, hostname) VALUES (?, ?, ?)", site,
                organization, hostname);
        final UUID environment = jdbc.queryForObject(
                "INSERT INTO environments (site_id, name) VALUES (?, 'production') RETURNING id", UUID.class, site);
        final String key = "om_pk_" + UUID.randomUUID().toString().replace("-", "");
        jdbc.update("INSERT INTO tracking_keys (environment_id, key) VALUES (?, ?)", environment, key);
        return new TestSite(organization, site, key);
    }

    /**
     * Deletes the site with its organization.
     *
     * @param jdbc the database
     */
    void delete(final JdbcTemplate jdbc) {
        jdbc.update("DELETE FROM organizations WHERE id = ?", organization);
    }
}
