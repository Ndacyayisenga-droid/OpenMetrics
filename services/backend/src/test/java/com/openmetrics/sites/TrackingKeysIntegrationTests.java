package com.openmetrics.sites;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.ValidationFailedAssertions;
import com.openmetrics.identity.TestIdentityProvider;
import com.openmetrics.sites.trackingkeys.ResolvedTrackingKey;
import com.openmetrics.sites.trackingkeys.TrackingKeyLookup;
import com.openmetrics.sites.trackingkeys.ValidationMode;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tracking keys end to end: reading and rotating them through the API, resolving them with
 * {@link TrackingKeyLookup} (the interface the ingest module uses). That no endpoint accepts them as credentials is
 * checked by {@code TenantIsolationIntegrationTests}.
 *
 * <p>Requests commit in the server's threads, so the users of the test provider and everything they created are
 * deleted after each test.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class TrackingKeysIntegrationTests extends AbstractIntegrationTest {

    private static final TestIdentityProvider IDP = new TestIdentityProvider();

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @DynamicPropertySource
    static void identityProvider(final DynamicPropertyRegistry registry) {
        registry.add("openmetrics.identity.issuer", () -> TestIdentityProvider.ISSUER);
        registry.add("openmetrics.identity.audience", () -> TestIdentityProvider.AUDIENCE);
        registry.add("openmetrics.identity.jwk-set-uri", () -> IDP.url() + "/jwks");
        registry.add("openmetrics.identity.userinfo-uri", () -> IDP.url() + "/userinfo");
    }

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TrackingKeyLookup lookup;

    /** The owner of {@link #organization}. */
    private String owner;

    private UUID organization;

    /** A site of {@link #organization} with the hostnames example.com and www.example.com. */
    private String site;

    @BeforeEach
    void signUpOwnerWithASite() throws IOException, InterruptedException {
        owner = signedUp("Ada Lovelace");
        organization = UUID.fromString(json(send("GET", "/api/v1/organizations", owner, null))
                .get("data").get(0).get("id").asString());
        final HttpResponse<String> created = send("POST", "/api/v1/organizations/" + organization + "/sites", owner,
                JSON.writeValueAsString(Map.of("name", "Example", "timezone", "Europe/Berlin",
                        "hostnames", List.of("example.com", "www.example.com"))));
        assertThat(created.statusCode()).as("status code of creating the site").isEqualTo(201);
        site = json(created).get("id").asString();
    }

    @AfterEach
    void deleteUsersAndTheirData() {
        final List<UUID> users = jdbc.queryForList("SELECT id FROM users WHERE idp_issuer = ?", UUID.class,
                TestIdentityProvider.ISSUER);
        for (final UUID user : users) {
            jdbc.update("""
                    DELETE FROM deletion_tasks WHERE request_id IN (SELECT id FROM deletion_requests WHERE requested_by = ?)
                    """, user);
            jdbc.update("DELETE FROM deletion_requests WHERE requested_by = ?", user);
            jdbc.update("DELETE FROM audit_log WHERE actor_id = ?", user);
            jdbc.update("""
                    DELETE FROM organizations WHERE id IN (SELECT organization_id FROM memberships WHERE user_id = ?)
                    """, user);
        }
        jdbc.update("DELETE FROM users WHERE idp_issuer = ?", TestIdentityProvider.ISSUER);
    }

    /** Registers a verified user with the test provider and returns an access token for them. */
    private static String signedUp(final String name) {
        final String subject = "user-" + UUID.randomUUID();
        IDP.userinfo(subject, Map.of("sub", subject, "email", subject + "@example.com", "email_verified", true,
                "name", name));
        return IDP.token(subject);
    }

    /** Signs up another user and makes them a member of {@link #organization} with the role. */
    private String member(final String role) throws IOException, InterruptedException {
        final String token = signedUp("Grace Hopper");
        final UUID user = UUID.fromString(json(send("GET", "/api/v1/me", token, null)).get("id").asString());
        jdbc.update("INSERT INTO memberships (organization_id, user_id, role) VALUES (?, ?, ?)", organization, user, role);
        return token;
    }

    private HttpResponse<String> send(final String method, final String path, final @Nullable String token,
            final @Nullable String body) throws IOException, InterruptedException {
        final HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        }
    }

    private static JsonNode json(final HttpResponse<String> response) {
        return JSON.readTree(response.body());
    }

    private HttpResponse<String> rotate(final String token, final String environment, final @Nullable String body)
            throws IOException, InterruptedException {
        return send("POST", "/api/v1/sites/" + site + "/tracking-keys/" + environment + "/rotate", token, body);
    }

    /** The current production key, read through the API. */
    private String productionKey() throws IOException, InterruptedException {
        final HttpResponse<String> response = send("GET", "/api/v1/sites/" + site + "/tracking-keys", owner, null);
        assertThat(response.statusCode()).as("status code of listing the keys").isEqualTo(200);
        return json(response).get("data").get(0).get("key").asString();
    }

    private static void assertProblem(final HttpResponse<String> response, final int status, final String code) {
        assertThat(response.statusCode()).as("status code").isEqualTo(status);
        assertThat(response.headers().firstValue("Content-Type")).as("content type").hasValue("application/problem+json");
        assertThat(json(response).get("code").asString()).as("reason code").isEqualTo(code);
        if ("validation_failed".equals(code)) {
            ValidationFailedAssertions.assertValidationFailed(response.body());
        }
    }

    @Nested
    class Listing {

        @Test
        void shouldListTheProductionKey() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> response = send("GET", "/api/v1/sites/" + site + "/tracking-keys", owner, null);

            // THEN
            assertThat(response.statusCode()).as("status code").isEqualTo(200);
            final JsonNode keys = json(response).get("data");
            assertThat(keys).as("keys").hasSize(1);
            assertThat(keys.get(0).get("environment").asString()).as("environment").isEqualTo("production");
            assertThat(keys.get(0).get("key").asString()).as("key").matches("om_pk_[A-Za-z0-9]{32}");
            assertThat(keys.get(0).get("created_at").isString()).as("created_at present").isTrue();
            assertThat(keys.get(0).get("previous_key").isNull()).as("previous key is null").isTrue();
        }

        @Test
        void shouldLetAViewerReadTheKeys() throws IOException, InterruptedException {
            // GIVEN
            final String viewer = member("viewer");

            // WHEN
            final HttpResponse<String> response = send("GET", "/api/v1/sites/" + site + "/tracking-keys", viewer, null);

            // THEN
            assertThat(response.statusCode()).as("status code").isEqualTo(200);
        }

        @Test
        void shouldHideTheKeysOfOtherOrganizations() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> response = send("GET", "/api/v1/sites/" + site + "/tracking-keys",
                    signedUp("Mallory"), null);

            // THEN
            assertProblem(response, 404, "not_found");
        }
    }

    @Nested
    class Rotate {

        @Test
        void shouldIssueANewKeyAndKeepThePreviousOneForTwentyFourHoursByDefault()
                throws IOException, InterruptedException {
            // GIVEN
            final String old = productionKey();
            final Instant before = Instant.now();

            // WHEN
            final HttpResponse<String> response = rotate(owner, "production", null);

            // THEN
            assertThat(response.statusCode()).as("status code").isEqualTo(200);
            final JsonNode key = json(response);
            assertThat(key.get("environment").asString()).as("environment").isEqualTo("production");
            assertThat(key.get("key").asString()).as("new key").matches("om_pk_[A-Za-z0-9]{32}").isNotEqualTo(old);
            assertThat(key.get("previous_key").get("key").asString()).as("previous key").isEqualTo(old);
            final Instant expiresAt = OffsetDateTime.parse(key.get("previous_key").get("expires_at").asString())
                    .toInstant();
            assertThat(expiresAt).as("end of the grace period")
                    .isBetween(before.plus(Duration.ofHours(24)).minusSeconds(5),
                            Instant.now().plus(Duration.ofHours(24)).plusSeconds(5));
            assertThat(lookup.resolve(old)).as("old key during the grace period").isPresent();
            assertThat(lookup.resolve(key.get("key").asString())).as("new key").isPresent();
        }

        @Test
        void shouldDisableTheOldKeyAtOnceWithoutAGracePeriod() throws IOException, InterruptedException {
            // GIVEN
            final String old = productionKey();

            // WHEN
            final HttpResponse<String> response = rotate(owner, "production", "{\"previous_key_grace_hours\":0}");

            // THEN
            assertThat(response.statusCode()).as("status code").isEqualTo(200);
            assertThat(json(response).get("previous_key").isNull()).as("previous key is null").isTrue();
            assertThat(lookup.resolve(old)).as("old key").isEmpty();
            assertThat(productionKey()).as("listed key").isEqualTo(json(response).get("key").asString());
        }

        @Test
        void shouldKeepOnlyOnePreviousKey() throws IOException, InterruptedException {
            // GIVEN
            final String first = productionKey();
            final String second = json(rotate(owner, "production", null)).get("key").asString();

            // WHEN
            final HttpResponse<String> response = rotate(owner, "production", null);

            // THEN
            assertThat(response.statusCode()).as("status code").isEqualTo(200);
            assertThat(json(response).get("previous_key").get("key").asString()).as("previous key").isEqualTo(second);
            assertThat(lookup.resolve(first)).as("first key").isEmpty();
            assertThat(lookup.resolve(second)).as("second key during the grace period").isPresent();
        }

        @Test
        void shouldStopAcceptingThePreviousKeyAfterTheGracePeriod() throws IOException, InterruptedException {
            // GIVEN
            final String old = productionKey();
            rotate(owner, "production", "{\"previous_key_grace_hours\":1}");

            // WHEN the grace period has passed
            jdbc.update("UPDATE tracking_keys SET expires_at = now() - interval '1 second' WHERE key = ?", old);

            // THEN
            assertThat(lookup.resolve(old)).as("old key").isEmpty();
            assertThat(json(send("GET", "/api/v1/sites/" + site + "/tracking-keys", owner, null))
                    .get("data").get(0).get("previous_key").isNull()).as("listed previous key is null").isTrue();
        }

        @Test
        void shouldRecordTheRotationWithoutTheKeys() throws IOException, InterruptedException {
            // WHEN
            rotate(owner, "production", "{\"previous_key_grace_hours\":2}");

            // THEN
            final Map<String, Object> entry = jdbc.queryForMap("""
                    SELECT action, target_type, target_id, details::text AS details FROM audit_log
                    WHERE organization_id = ? AND action = 'tracking_key.rotated'
                    """, organization);
            assertThat(entry.get("target_type")).as("target type").isEqualTo("site");
            assertThat(entry.get("target_id")).as("target ID").isEqualTo(UUID.fromString(site));
            final JsonNode details = JSON.readTree((String) entry.get("details"));
            assertThat(details.get("environment").asString()).as("environment").isEqualTo("production");
            assertThat(details.get("previous_key_grace_hours").asString()).as("grace hours").isEqualTo("2");
            assertThat((String) entry.get("details")).as("details").doesNotContain("om_pk_");
        }

        @Test
        void shouldRejectAGracePeriodLongerThanAWeek() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> response = rotate(owner, "production", "{\"previous_key_grace_hours\":169}");

            // THEN
            assertProblem(response, 422, "validation_failed");
        }

        @Test
        void shouldRefuseAnUnknownEnvironment() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> response = rotate(owner, "staging", null);

            // THEN
            assertProblem(response, 404, "not_found");
        }

        @Test
        void shouldForbidAViewerToRotate() throws IOException, InterruptedException {
            // GIVEN
            final String old = productionKey();

            // WHEN
            final HttpResponse<String> response = rotate(member("viewer"), "production", null);

            // THEN
            assertProblem(response, 403, "forbidden");
            assertThat(productionKey()).as("current key").isEqualTo(old);
        }

        @Test
        void shouldLetAnAdminRotate() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> response = rotate(member("admin"), "production", null);

            // THEN
            assertThat(response.statusCode()).as("status code").isEqualTo(200);
        }

        @Test
        void shouldHideTheSiteFromStrangers() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> response = rotate(signedUp("Mallory"), "production", null);

            // THEN
            assertProblem(response, 404, "not_found");
        }
    }

    @Nested
    class CreateEnvironment {

        private HttpResponse<String> create(final String token, final String name) throws IOException, InterruptedException {
            return send("POST", "/api/v1/sites/" + site + "/environments", token,
                    JSON.writeValueAsString(Map.of("name", name)));
        }

        @Test
        void shouldAddAnEnvironmentWithItsOwnKey() throws IOException, InterruptedException {
            // GIVEN
            final String production = productionKey();

            // WHEN
            final HttpResponse<String> response = create(owner, "staging");

            // THEN
            assertThat(response.statusCode()).as("status code").isEqualTo(201);
            final JsonNode key = json(response);
            assertThat(key.get("environment").asString()).as("environment").isEqualTo("staging");
            assertThat(key.get("key").asString()).as("key").matches("om_pk_[A-Za-z0-9]{32}").isNotEqualTo(production);
            assertThat(key.get("previous_key").isNull()).as("previous key is null").isTrue();
            final Optional<ResolvedTrackingKey> resolved = lookup.resolve(key.get("key").asString());
            assertThat(resolved).as("resolved key").isPresent();
            assertThat(resolved.get().environment()).as("resolved environment").isEqualTo("staging");
            assertThat(resolved.get().siteId()).as("resolved site").isEqualTo(UUID.fromString(site));
            assertThat(lookup.resolve(production).orElseThrow().environment()).as("production key's environment")
                    .isEqualTo("production");
        }

        @Test
        void shouldListEveryEnvironmentsKey() throws IOException, InterruptedException {
            // GIVEN
            create(owner, "staging");

            // WHEN
            final JsonNode keys = json(send("GET", "/api/v1/sites/" + site + "/tracking-keys", owner, null)).get("data");

            // THEN
            assertThat(keys).as("keys").hasSize(2);
            assertThat(List.of(keys.get(0).get("environment").asString(), keys.get(1).get("environment").asString()))
                    .as("environments").containsExactly("production", "staging");
            assertThat(json(send("GET", "/api/v1/sites/" + site, owner, null)).get("environments").toString())
                    .as("environments of the site").isEqualTo("[\"production\",\"staging\"]");
            assertThat(json(send("GET", "/api/v1/organizations/" + organization + "/sites", owner, null)).get("data")
                    .get(0).get("environments").toString()).as("environments in the site list")
                    .isEqualTo("[\"production\",\"staging\"]");
        }

        @Test
        void shouldLetTheNewEnvironmentsKeyBeRotated() throws IOException, InterruptedException {
            // GIVEN
            final String old = json(create(owner, "staging")).get("key").asString();

            // WHEN
            final HttpResponse<String> response = rotate(owner, "staging", "{\"previous_key_grace_hours\":0}");

            // THEN
            assertThat(response.statusCode()).as("status code").isEqualTo(200);
            assertThat(lookup.resolve(old)).as("old key").isEmpty();
        }

        @Test
        void shouldRefuseAnEnvironmentTheSiteAlreadyHas() throws IOException, InterruptedException {
            // GIVEN
            create(owner, "staging");

            // WHEN
            final HttpResponse<String> response = create(owner, "staging");

            // THEN
            assertProblem(response, 409, "conflict");
            assertProblem(create(owner, "production"), 409, "conflict");
        }

        @Test
        void shouldRefuseAnEleventhEnvironment() throws IOException, InterruptedException {
            // GIVEN production and nine more
            for (int i = 1; i <= 9; i++) {
                assertThat(create(owner, "env" + i).statusCode()).as("status code of environment " + i).isEqualTo(201);
            }

            // WHEN
            final HttpResponse<String> response = create(owner, "env10");

            // THEN
            assertProblem(response, 409, "conflict");
            assertThat(json(send("GET", "/api/v1/sites/" + site + "/tracking-keys", owner, null)).get("data"))
                    .as("keys").hasSize(10);
        }

        @Test
        void shouldRejectAnInvalidName() throws IOException, InterruptedException {
            // THEN
            assertProblem(create(owner, "Staging"), 422, "validation_failed");
            assertProblem(create(owner, "1st"), 422, "validation_failed");
            assertProblem(create(owner, "a".repeat(33)), 422, "validation_failed");
            assertProblem(send("POST", "/api/v1/sites/" + site + "/environments", owner, "{}"), 422,
                    "validation_failed");
        }

        @Test
        void shouldRecordTheEnvironmentWithoutItsKey() throws IOException, InterruptedException {
            // WHEN
            create(owner, "staging");

            // THEN
            final Map<String, Object> entry = jdbc.queryForMap("""
                    SELECT target_type, target_id, details::text AS details FROM audit_log
                    WHERE organization_id = ? AND action = 'environment.created'
                    """, organization);
            assertThat(entry.get("target_type")).as("target type").isEqualTo("site");
            assertThat(entry.get("target_id")).as("target ID").isEqualTo(UUID.fromString(site));
            assertThat(JSON.readTree((String) entry.get("details")).get("environment").asString()).as("environment")
                    .isEqualTo("staging");
            assertThat((String) entry.get("details")).as("details").doesNotContain("om_pk_");
        }

        @Test
        void shouldForbidAViewerToAddAnEnvironment() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> response = create(member("viewer"), "staging");

            // THEN
            assertProblem(response, 403, "forbidden");
            assertThat(json(send("GET", "/api/v1/sites/" + site + "/tracking-keys", owner, null)).get("data"))
                    .as("keys").hasSize(1);
        }

        @Test
        void shouldLetAnAdminAddAnEnvironment() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> response = create(member("admin"), "staging");

            // THEN
            assertThat(response.statusCode()).as("status code").isEqualTo(201);
        }

        @Test
        void shouldHideTheSiteFromStrangers() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> response = create(signedUp("Mallory"), "staging");

            // THEN
            assertProblem(response, 404, "not_found");
        }
    }

    @Nested
    class Environments {

        private HttpResponse<String> update(final String token, final String environment, final String body)
                throws IOException, InterruptedException {
            return send("PATCH", "/api/v1/sites/" + site + "/environments/" + environment, token, body);
        }

        private HttpResponse<String> list(final String token) throws IOException, InterruptedException {
            return send("GET", "/api/v1/sites/" + site + "/environments", token, null);
        }

        @Test
        void shouldListEveryEnvironmentWithValidationOff() throws IOException, InterruptedException {
            // GIVEN
            send("POST", "/api/v1/sites/" + site + "/environments", owner, "{\"name\":\"staging\"}");

            // WHEN
            final HttpResponse<String> response = list(member("viewer"));

            // THEN
            assertThat(response.statusCode()).as("status code").isEqualTo(200);
            final JsonNode data = json(response).get("data");
            assertThat(data.valueStream().map(environment -> environment.get("name").asString() + " "
                    + environment.get("validation_mode").asString())).containsExactly("production off", "staging off");
            assertThat(OffsetDateTime.parse(data.get(0).get("created_at").asString())).as("created_at")
                    .isBefore(OffsetDateTime.now().plusMinutes(1));
        }

        @Test
        void shouldChangeTheValidationModeOfOneEnvironment() throws IOException, InterruptedException {
            // GIVEN
            final String staging = json(send("POST", "/api/v1/sites/" + site + "/environments", owner,
                    "{\"name\":\"staging\"}")).get("key").asString();

            // WHEN
            final HttpResponse<String> response = update(owner, "staging", "{\"validation_mode\":\"enforce\"}");

            // THEN
            assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
            assertThat(json(response).get("name").asString()).isEqualTo("staging");
            assertThat(json(response).get("validation_mode").asString()).isEqualTo("enforce");
            assertThat(json(list(owner)).get("data").valueStream()
                    .map(environment -> environment.get("validation_mode").asString())).containsExactly("off", "enforce");
            assertThat(lookup.resolve(staging).orElseThrow().validationMode()).as("resolved mode")
                    .isEqualTo(ValidationMode.ENFORCE);
            assertThat(lookup.resolve(productionKey()).orElseThrow().validationMode()).as("production's mode")
                    .isEqualTo(ValidationMode.OFF);
        }

        @Test
        void shouldRecordTheChange() throws IOException, InterruptedException {
            // WHEN
            update(owner, "production", "{\"validation_mode\":\"warn\"}");

            // THEN
            final String details = jdbc.queryForObject("""
                    SELECT details::text FROM audit_log WHERE organization_id = ? AND action = 'environment.updated'
                    """, String.class, organization);
            assertThat(JSON.readTree(details).get("environment").asString()).isEqualTo("production");
            assertThat(JSON.readTree(details).get("validation_mode").asString()).isEqualTo("warn");
        }

        @Test
        void shouldRejectAnUnknownMode() throws IOException, InterruptedException {
            // THEN
            assertProblem(update(owner, "production", "{\"validation_mode\":\"strict\"}"), 422, "validation_failed");
            assertProblem(update(owner, "production", "{}"), 422, "validation_failed");
            assertProblem(update(owner, "production", "{\"validation_mode\":null}"), 422, "validation_failed");
        }

        @Test
        void shouldRefuseAnUnknownEnvironment() throws IOException, InterruptedException {
            // THEN
            assertProblem(update(owner, "staging", "{\"validation_mode\":\"warn\"}"), 404, "not_found");
        }

        @Test
        void shouldLetOnlyOwnersAndAdminsChangeTheMode() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> viewer = update(member("viewer"), "production", "{\"validation_mode\":\"warn\"}");
            final HttpResponse<String> admin = update(member("admin"), "production", "{\"validation_mode\":\"enforce\"}");

            // THEN
            assertProblem(viewer, 403, "forbidden");
            assertThat(admin.statusCode()).as(admin.body()).isEqualTo(200);
        }

        @Test
        void shouldHideTheSiteFromStrangers() throws IOException, InterruptedException {
            // GIVEN
            final String stranger = signedUp("Mallory");

            // THEN
            assertProblem(list(stranger), 404, "not_found");
            assertProblem(update(stranger, "production", "{\"validation_mode\":\"warn\"}"), 404, "not_found");
        }
    }

    @Nested
    class Lookup {

        @Test
        void shouldResolveTheKeyToItsSiteEnvironmentHostnamesAndTimezone() throws IOException, InterruptedException {
            // WHEN
            final Optional<ResolvedTrackingKey> resolved = lookup.resolve(productionKey());

            // THEN
            assertThat(resolved).as("resolved key").isPresent();
            assertThat(resolved.get().organizationId()).as("organization").isEqualTo(organization);
            assertThat(resolved.get().siteId()).as("site").isEqualTo(UUID.fromString(site));
            assertThat(resolved.get().environment()).as("environment").isEqualTo("production");
            assertThat(resolved.get().hostnames()).as("hostnames")
                    .isEqualTo(Set.of("example.com", "www.example.com"));
            assertThat(resolved.get().timezone()).as("timezone").isEqualTo("Europe/Berlin");
        }

        @Test
        void shouldNotResolveAnUnknownKey() {
            // WHEN
            final Optional<ResolvedTrackingKey> resolved = lookup.resolve("om_pk_" + "A".repeat(32));

            // THEN
            assertThat(resolved).as("resolved key").isEmpty();
        }

        @Test
        void shouldNotResolveTheKeyOfADeletedSite() throws IOException, InterruptedException {
            // GIVEN
            final String key = productionKey();

            // WHEN
            final HttpResponse<String> deleted = send("DELETE", "/api/v1/sites/" + site, owner, null);

            // THEN
            assertThat(deleted.statusCode()).as("status code of deleting the site").isEqualTo(202);
            assertThat(lookup.resolve(key)).as("resolved key").isEmpty();
        }
    }
}
