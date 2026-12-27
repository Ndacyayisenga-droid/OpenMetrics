package com.openmetrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * Inserts and reads every table of the Phase 1 core schema ({@code db/postgres/V2}, {@code V3})
 * and checks the constraints the application relies on.
 *
 * <p>Every test runs in a transaction that is rolled back, so tests do not see each other's rows.
 * PostgreSQL aborts a transaction after a failed statement, so a statement expected to fail is
 * always the last one of its test.
 */
@SpringBootTest
@Transactional
class CoreSchemaIntegrationTests extends AbstractIntegrationTest {

    private static final String ISSUER = "https://auth.openmetrics.localhost";

    @Autowired
    private JdbcTemplate jdbc;

    @Nested
    class Users {

        @Test
        void shouldStoreTheProfileWithGeneratedIdAndTimestamps() {
            // GIVEN
            final UUID id = insertUser("subject-1", "ada@example.com");

            // WHEN
            final Map<String, Object> row = jdbc.queryForMap("SELECT * FROM users WHERE id = ?", id);

            // THEN
            assertThat(id.version()).as("generated ID is a UUIDv7").isEqualTo(7);
            assertThat(row).as("stored user")
                    .containsEntry("idp_issuer", ISSUER)
                    .containsEntry("idp_subject", "subject-1")
                    .containsEntry("email", "ada@example.com")
                    .containsEntry("display_name", null)
                    .containsEntry("locale", "en");
            assertThat(row.get("created_at")).as("created_at").isNotNull();
            assertThat(row.get("updated_at")).as("updated_at").isNotNull();
        }

        @Test
        void shouldUpdateUpdatedAtOnChange() {
            // GIVEN
            final UUID id = insertUser("subject-1", "ada@example.com");
            jdbc.update("UPDATE users SET updated_at = now() - interval '1 day' WHERE id = ?", id);

            // WHEN
            jdbc.update("UPDATE users SET display_name = 'Ada' WHERE id = ?", id);

            // THEN
            final Map<String, Object> row = jdbc.queryForMap("SELECT created_at, updated_at FROM users WHERE id = ?", id);
            assertThat(((Timestamp) row.get("updated_at")).toInstant())
                    .as("updated_at set to the time of the update by the trigger")
                    .isAfterOrEqualTo(((Timestamp) row.get("created_at")).toInstant());
        }

        @Test
        void shouldRejectASecondProfileForTheSameIdentity() {
            // GIVEN
            insertUser("subject-1", "ada@example.com");

            // WHEN / THEN
            assertThatThrownBy(() -> insertUser("subject-1", "other@example.com"))
                    .as("same issuer and subject")
                    .isInstanceOf(DuplicateKeyException.class)
                    .hasMessageContaining("users_idp_identity_key");
        }

        @Test
        void shouldAllowTheSameSubjectFromAnotherIssuer() {
            // GIVEN
            insertUser("subject-1", "ada@example.com");

            // WHEN
            jdbc.update("INSERT INTO users (idp_issuer, idp_subject, email) VALUES (?, ?, ?)",
                    "https://other-issuer.example.com", "subject-1", "ada@example.com");

            // THEN
            assertThat(count("users")).as("users").isEqualTo(2);
        }

        @Test
        void shouldRejectAnInvalidLocale() {
            // WHEN / THEN
            assertThatThrownBy(() -> jdbc.update(
                    "INSERT INTO users (idp_issuer, idp_subject, email, locale) VALUES (?, ?, ?, ?)",
                    ISSUER, "subject-1", "ada@example.com", "not a locale"))
                    .as("locale that is not a BCP 47 tag")
                    .isInstanceOf(DataIntegrityViolationException.class);
        }
    }

    @Nested
    class OrganizationsAndMemberships {

        @Test
        void shouldStoreAnOrganizationWithItsMembers() {
            // GIVEN
            final UUID organization = insertOrganization("Acme");
            final UUID owner = insertUser("subject-1", "ada@example.com");
            final UUID viewer = insertUser("subject-2", "grace@example.com");

            // WHEN
            insertMembership(organization, owner, "owner");
            insertMembership(organization, viewer, "viewer");

            // THEN
            assertThat(jdbc.queryForObject("SELECT name FROM organizations WHERE id = ?", String.class, organization))
                    .as("organization name").isEqualTo("Acme");
            assertThat(jdbc.queryForList(
                    "SELECT role FROM memberships WHERE organization_id = ? ORDER BY role", String.class, organization))
                    .as("roles in the organization").containsExactly("owner", "viewer");
            assertThat(jdbc.queryForObject(
                    "SELECT organization_id FROM memberships WHERE user_id = ?", UUID.class, viewer))
                    .as("organization of the viewer").isEqualTo(organization);
        }

        @Test
        void shouldAcceptEveryRoleOfTheContract() {
            // GIVEN
            final UUID organization = insertOrganization("Acme");

            // WHEN
            for (final String role : List.of("owner", "admin", "editor", "viewer")) {
                insertMembership(organization, insertUser("subject-" + role, role + "@example.com"), role);
            }

            // THEN
            assertThat(jdbc.queryForList(
                    "SELECT role FROM memberships WHERE organization_id = ? ORDER BY role", String.class, organization))
                    .as("roles in the organization").containsExactly("admin", "editor", "owner", "viewer");
        }

        @Test
        void shouldRejectAnUnknownRole() {
            // GIVEN
            final UUID organization = insertOrganization("Acme");
            final UUID user = insertUser("subject-1", "ada@example.com");

            // WHEN / THEN
            assertThatThrownBy(() -> insertMembership(organization, user, "billing"))
                    .as("role that does not exist")
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("memberships_role_check");
        }

        @Test
        void shouldRejectASecondMembershipInTheSameOrganization() {
            // GIVEN
            final UUID organization = insertOrganization("Acme");
            final UUID user = insertUser("subject-1", "ada@example.com");
            insertMembership(organization, user, "admin");

            // WHEN / THEN
            assertThatThrownBy(() -> insertMembership(organization, user, "viewer"))
                    .as("one role per user and organization")
                    .isInstanceOf(DuplicateKeyException.class);
        }

        @Test
        void shouldDeleteMembershipsWithTheirUser() {
            // GIVEN
            final UUID organization = insertOrganization("Acme");
            final UUID user = insertUser("subject-1", "ada@example.com");
            insertMembership(organization, user, "owner");

            // WHEN
            jdbc.update("DELETE FROM users WHERE id = ?", user);

            // THEN
            assertThat(count("memberships")).as("memberships after deleting the user").isZero();
            assertThat(count("organizations")).as("organizations after deleting the user").isEqualTo(1);
        }
    }

    @Nested
    class SitesAndKeys {

        @Test
        void shouldRejectAnInvalidReportingCurrency() {
            // GIVEN
            final UUID site = insertSite(insertOrganization("Acme"), "Shop", "Europe/Berlin");

            // WHEN / THEN
            assertThatThrownBy(() -> jdbc.update("UPDATE sites SET reporting_currency = 'eu' WHERE id = ?", site))
                    .as("a reporting currency that is not three capital letters")
                    .isInstanceOf(DataIntegrityViolationException.class);
        }

        @Test
        void shouldStoreASiteWithHostnamesEnvironmentAndKey() {
            // GIVEN
            final UUID organization = insertOrganization("Acme");

            // WHEN
            final UUID site = insertSite(organization, "Shop", "Europe/Berlin");
            insertHostname(site, organization, "shop.example.com");
            insertHostname(site, organization, "www.shop.example.com");
            final UUID environment = insertEnvironment(site, "production");
            insertKey(environment, "om_pk_7Hq2Lx9RtV4mNc8Ws3Jd", null);

            // THEN
            assertThat(jdbc.queryForMap("SELECT name, timezone, status, reporting_currency FROM sites WHERE id = ?",
                    site))
                    .as("stored site")
                    .containsEntry("name", "Shop")
                    .containsEntry("timezone", "Europe/Berlin")
                    .containsEntry("status", "active")
                    .containsEntry("reporting_currency", "EUR");
            assertThat(jdbc.queryForList(
                    "SELECT hostname FROM site_hostnames WHERE site_id = ? ORDER BY hostname", String.class, site))
                    .as("hostnames").containsExactly("shop.example.com", "www.shop.example.com");
            assertThat(jdbc.queryForMap("""
                    SELECT s.id AS site_id, e.name AS environment
                    FROM tracking_keys k
                    JOIN environments e ON e.id = k.environment_id
                    JOIN sites s ON s.id = e.site_id
                    WHERE k.key = ? AND (k.expires_at IS NULL OR k.expires_at > now()) AND s.status = 'active'
                    """, "om_pk_7Hq2Lx9RtV4mNc8Ws3Jd"))
                    .as("key resolved to site and environment, as ingest does")
                    .containsEntry("site_id", site)
                    .containsEntry("environment", "production");
        }

        @Test
        void shouldRejectAHostnameUsedByAnotherSiteOfTheOrganization() {
            // GIVEN
            final UUID organization = insertOrganization("Acme");
            final UUID shop = insertSite(organization, "Shop", "UTC");
            final UUID blog = insertSite(organization, "Blog", "UTC");
            insertHostname(shop, organization, "example.com");

            // WHEN / THEN
            assertThatThrownBy(() -> insertHostname(blog, organization, "example.com"))
                    .as("hostname already used in the organization")
                    .isInstanceOf(DuplicateKeyException.class)
                    .hasMessageContaining("site_hostnames_organization_hostname_key");
        }

        @Test
        void shouldAllowTheSameHostnameInAnotherOrganization() {
            // GIVEN
            final UUID acme = insertOrganization("Acme");
            final UUID globex = insertOrganization("Globex");
            insertHostname(insertSite(acme, "Shop", "UTC"), acme, "example.com");

            // WHEN
            insertHostname(insertSite(globex, "Shop", "UTC"), globex, "example.com");

            // THEN
            assertThat(count("site_hostnames")).as("hostnames").isEqualTo(2);
        }

        @Test
        void shouldRejectAHostnameWhoseOrganizationDoesNotMatchTheSite() {
            // GIVEN
            final UUID acme = insertOrganization("Acme");
            final UUID globex = insertOrganization("Globex");
            final UUID site = insertSite(acme, "Shop", "UTC");

            // WHEN / THEN
            assertThatThrownBy(() -> insertHostname(site, globex, "example.com"))
                    .as("organization_id must be the site's")
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("site_hostnames_site_fkey");
        }

        @Test
        void shouldRejectAnUppercaseHostname() {
            // GIVEN
            final UUID organization = insertOrganization("Acme");
            final UUID site = insertSite(organization, "Shop", "UTC");

            // WHEN / THEN
            assertThatThrownBy(() -> insertHostname(site, organization, "Example.com"))
                    .as("hostnames are stored in lowercase")
                    .isInstanceOf(DataIntegrityViolationException.class);
        }

        @Test
        void shouldRejectASecondEnvironmentWithTheSameName() {
            // GIVEN
            final UUID site = insertSite(insertOrganization("Acme"), "Shop", "UTC");
            insertEnvironment(site, "production");

            // WHEN / THEN
            assertThatThrownBy(() -> insertEnvironment(site, "production"))
                    .as("one production environment per site")
                    .isInstanceOf(DuplicateKeyException.class);
        }

        @Test
        void shouldKeepThePreviousKeyDuringItsGracePeriod() {
            // GIVEN
            final UUID environment = insertEnvironment(insertSite(insertOrganization("Acme"), "Shop", "UTC"), "production");
            insertKey(environment, "om_pk_previousKey0000000", null);

            // WHEN: rotation with a 24-hour grace period
            jdbc.update("UPDATE tracking_keys SET expires_at = ? WHERE environment_id = ? AND expires_at IS NULL",
                    Timestamp.from(Instant.now().plus(24, ChronoUnit.HOURS)), environment);
            insertKey(environment, "om_pk_currentKey00000000", null);

            // THEN
            assertThat(jdbc.queryForList("""
                    SELECT key FROM tracking_keys
                    WHERE environment_id = ? AND (expires_at IS NULL OR expires_at > now())
                    ORDER BY key
                    """, String.class, environment))
                    .as("working keys").containsExactly("om_pk_currentKey00000000", "om_pk_previousKey0000000");
        }

        @Test
        void shouldRejectASecondCurrentKeyForTheSameEnvironment() {
            // GIVEN
            final UUID environment = insertEnvironment(insertSite(insertOrganization("Acme"), "Shop", "UTC"), "production");
            insertKey(environment, "om_pk_firstKey0000000000", null);

            // WHEN / THEN
            assertThatThrownBy(() -> insertKey(environment, "om_pk_secondKey000000000", null))
                    .as("at most one current key per environment")
                    .isInstanceOf(DuplicateKeyException.class)
                    .hasMessageContaining("tracking_keys_one_current_per_environment_idx");
        }

        @Test
        void shouldRejectAMalformedKey() {
            // GIVEN
            final UUID environment = insertEnvironment(insertSite(insertOrganization("Acme"), "Shop", "UTC"), "production");

            // WHEN / THEN
            assertThatThrownBy(() -> insertKey(environment, "om_sk_secretLooking0000", null))
                    .as("only public keys (om_pk_) are stored here")
                    .isInstanceOf(DataIntegrityViolationException.class);
        }

        @Test
        void shouldRejectAnUnknownSiteStatus() {
            // GIVEN
            final UUID site = insertSite(insertOrganization("Acme"), "Shop", "UTC");

            // WHEN / THEN
            assertThatThrownBy(() -> jdbc.update("UPDATE sites SET status = 'archived' WHERE id = ?", site))
                    .as("status other than active or deleting")
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("sites_status_check");
        }

        @Test
        void shouldDeleteEverythingOfASiteWithItsOrganization() {
            // GIVEN
            final UUID organization = insertOrganization("Acme");
            final UUID site = insertSite(organization, "Shop", "UTC");
            insertHostname(site, organization, "example.com");
            insertKey(insertEnvironment(site, "production"), "om_pk_7Hq2Lx9RtV4mNc8Ws3Jd", null);

            // WHEN
            jdbc.update("DELETE FROM organizations WHERE id = ?", organization);

            // THEN
            assertThat(count("sites")).as("sites").isZero();
            assertThat(count("site_hostnames")).as("hostnames").isZero();
            assertThat(count("environments")).as("environments").isZero();
            assertThat(count("tracking_keys")).as("tracking keys").isZero();
        }
    }

    private UUID insertUser(final String subject, final String email) {
        return jdbc.queryForObject(
                "INSERT INTO users (idp_issuer, idp_subject, email) VALUES (?, ?, ?) RETURNING id",
                UUID.class, ISSUER, subject, email);
    }

    private UUID insertOrganization(final String name) {
        return jdbc.queryForObject("INSERT INTO organizations (name) VALUES (?) RETURNING id", UUID.class, name);
    }

    private void insertMembership(final UUID organization, final UUID user, final String role) {
        jdbc.update("INSERT INTO memberships (organization_id, user_id, role) VALUES (?, ?, ?)", organization, user, role);
    }

    private UUID insertSite(final UUID organization, final String name, final String timezone) {
        return jdbc.queryForObject(
                "INSERT INTO sites (organization_id, name, timezone) VALUES (?, ?, ?) RETURNING id",
                UUID.class, organization, name, timezone);
    }

    private void insertHostname(final UUID site, final UUID organization, final String hostname) {
        jdbc.update("INSERT INTO site_hostnames (site_id, organization_id, hostname) VALUES (?, ?, ?)",
                site, organization, hostname);
    }

    private UUID insertEnvironment(final UUID site, final String name) {
        return jdbc.queryForObject(
                "INSERT INTO environments (site_id, name) VALUES (?, ?) RETURNING id", UUID.class, site, name);
    }

    private void insertKey(final UUID environment, final String key, final Instant expiresAt) {
        jdbc.update("INSERT INTO tracking_keys (environment_id, key, expires_at) VALUES (?, ?, ?)",
                environment, key, expiresAt == null ? null : Timestamp.from(expiresAt));
    }

    private int count(final String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
    }
}
