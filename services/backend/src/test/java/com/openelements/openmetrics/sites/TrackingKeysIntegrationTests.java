package com.openelements.openmetrics.sites;

import static org.assertj.core.api.Assertions.assertThat;

import com.openelements.openmetrics.AbstractIntegrationTest;
import com.openelements.openmetrics.identity.TestIdentityProvider;
import com.openelements.openmetrics.sites.trackingkeys.ResolvedTrackingKey;
import com.openelements.openmetrics.sites.trackingkeys.TrackingKeyLookup;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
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
import org.yaml.snakeyaml.Yaml;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tracking keys end to end: reading and rotating them through the API, resolving them with
 * {@link TrackingKeyLookup} (the interface the ingest module uses) and refusing them as credentials on every
 * Management and Stats endpoint of the contract.
 *
 * <p>Requests commit in the server's threads, so the users of the test provider and everything they created are
 * deleted after each test.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class TrackingKeysIntegrationTests extends AbstractIntegrationTest {

    private static final TestIdentityProvider IDP = new TestIdentityProvider();

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final Path CONTRACT = Path.of("../../contracts/openapi.yaml");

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

    @Nested
    class Credentials {

        private static final Pattern PATH_PARAMETER = Pattern.compile("\\{([a-z_]+)}");

        private static final Set<String> METHODS = Set.of("get", "post", "put", "patch", "delete");

        /** Every Management and Stats operation of the contract, with its path parameters filled in. */
        private List<String[]> operations() throws IOException {
            final Map<String, Object> contract;
            try (InputStream in = Files.newInputStream(CONTRACT)) {
                contract = new Yaml().load(in);
            }
            @SuppressWarnings("unchecked")
            final Map<String, Map<String, Object>> paths = (Map<String, Map<String, Object>>) contract.get("paths");
            final List<String[]> operations = new ArrayList<>();
            paths.forEach((template, item) -> {
                if (!template.startsWith("/api/v1/")) {
                    return;
                }
                final Matcher parameters = PATH_PARAMETER.matcher(template);
                final String path = parameters.replaceAll(parameter -> switch (parameter.group(1)) {
                    case "site_id" -> site;
                    case "organization_id" -> organization.toString();
                    case "environment" -> "production";
                    case "hostname" -> "example.com";
                    default -> UUID.randomUUID().toString();
                });
                item.keySet().stream().filter(METHODS::contains)
                        .forEach(method -> operations.add(new String[] {method.toUpperCase(), path}));
            });
            return operations;
        }

        @Test
        void shouldRefuseATrackingKeyOnEveryManagementAndStatsEndpoint() throws IOException, InterruptedException {
            // GIVEN
            final String key = productionKey();
            final List<String[]> operations = operations();
            assertThat(operations).as("operations of the contract").hasSizeGreaterThan(15);

            for (final String[] operation : operations) {
                // WHEN
                final HttpResponse<String> response = send(operation[0], operation[1], key, "{}");

                // THEN
                assertThat(response.statusCode()).as("status code of %s %s with a tracking key", operation[0],
                        operation[1]).isEqualTo(401);
                assertThat(json(response).get("code").asString()).as("reason code of %s %s", operation[0],
                        operation[1]).isEqualTo("unauthenticated");
            }
            assertThat(productionKey()).as("key after all requests").isEqualTo(key);
        }
    }
}
