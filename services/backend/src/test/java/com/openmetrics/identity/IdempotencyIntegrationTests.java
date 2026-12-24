package com.openmetrics.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.ValidationFailedAssertions;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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
 * The {@code Idempotency-Key} header on Management API writes, end to end: replays, a key reused for another
 * request, a request still running, expiry, scoping to the user and the header's format. Uses the Sites and
 * Tracking keys endpoints as writes.
 *
 * <p>Requests commit in the server's threads, so the users of the test provider and everything they created are
 * deleted after each test.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class IdempotencyIntegrationTests extends AbstractIntegrationTest {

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

    private String user;

    private UUID organization;

    @BeforeEach
    void signUp() throws IOException, InterruptedException {
        user = signedUp();
        organization = UUID.fromString(json(send("GET", "/api/v1/organizations", user, null, null))
                .get("data").get(0).get("id").asString());
    }

    @AfterEach
    void deleteUsersAndTheirData() {
        final List<UUID> users = jdbc.queryForList("SELECT id FROM users WHERE idp_issuer = ?", UUID.class,
                TestIdentityProvider.ISSUER);
        for (final UUID id : users) {
            jdbc.update("DELETE FROM audit_log WHERE actor_id = ?", id);
            jdbc.update("""
                    DELETE FROM organizations WHERE id IN (SELECT organization_id FROM memberships WHERE user_id = ?)
                    """, id);
        }
        jdbc.update("DELETE FROM users WHERE idp_issuer = ?", TestIdentityProvider.ISSUER);
    }

    private static String signedUp() {
        final String subject = "user-" + UUID.randomUUID();
        IDP.userinfo(subject, Map.of("sub", subject, "email", subject + "@example.com", "email_verified", true,
                "name", "Ada Lovelace"));
        return IDP.token(subject);
    }

    private HttpResponse<String> send(final String method, final String path, final String token,
            final @Nullable String idempotencyKey, final @Nullable String body) throws IOException, InterruptedException {
        final HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        if (idempotencyKey != null) {
            request.header("Idempotency-Key", idempotencyKey);
        }
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        }
    }

    private static JsonNode json(final HttpResponse<String> response) {
        return JSON.readTree(response.body());
    }

    private static String site(final String name, final String hostname) {
        return JSON.writeValueAsString(Map.of("name", name, "timezone", "Europe/Berlin", "hostnames", List.of(hostname)));
    }

    private HttpResponse<String> createSite(final @Nullable String key, final String body)
            throws IOException, InterruptedException {
        return send("POST", "/api/v1/organizations/" + organization + "/sites", user, key, body);
    }

    private int sites() {
        return jdbc.queryForObject("SELECT count(*) FROM sites WHERE organization_id = ?", Integer.class, organization);
    }

    private static void assertProblem(final HttpResponse<String> response, final int status, final String code) {
        assertThat(response.statusCode()).as("status code").isEqualTo(status);
        assertThat(response.headers().firstValue("Content-Type")).as("content type").hasValue("application/problem+json");
        assertThat(json(response).get("code").asString()).as("reason code").isEqualTo(code);
        if ("validation_failed".equals(code)) {
            ValidationFailedAssertions.assertValidationFailed(response.body());
        }
    }

    @Test
    void shouldReplayTheFirstResponseAndCreateOnlyOneSite() throws IOException, InterruptedException {
        // GIVEN
        final String key = UUID.randomUUID().toString();
        final HttpResponse<String> first = createSite(key, site("Shop", "shop.example.com"));

        // WHEN
        final HttpResponse<String> repeated = createSite(key, site("Shop", "shop.example.com"));

        // THEN
        assertThat(first.statusCode()).as("status code of the first request").isEqualTo(201);
        assertThat(first.headers().firstValue("Idempotency-Replayed")).as("first marked as replay").isEmpty();
        assertThat(repeated.statusCode()).as("status code of the repeat").isEqualTo(201);
        assertThat(repeated.headers().firstValue("Idempotency-Replayed")).as("replay header").hasValue("true");
        assertThat(repeated.headers().firstValue("Location")).as("location").isEqualTo(first.headers().firstValue("Location"));
        assertThat(repeated.headers().firstValue("Content-Type")).as("content type")
                .isEqualTo(first.headers().firstValue("Content-Type"));
        assertThat(repeated.body()).as("body").isEqualTo(first.body());
        assertThat(sites()).as("sites").isEqualTo(1);
    }

    @Test
    void shouldReplayAnErrorResponseToo() throws IOException, InterruptedException {
        // GIVEN
        final String key = UUID.randomUUID().toString();
        createSite(null, site("Taken", "taken.example.com"));
        final HttpResponse<String> first = createSite(key, site("Again", "taken.example.com"));

        // WHEN the hostname is free again
        jdbc.update("DELETE FROM sites WHERE organization_id = ?", organization);
        final HttpResponse<String> repeated = createSite(key, site("Again", "taken.example.com"));

        // THEN
        assertProblem(first, 409, "conflict");
        assertProblem(repeated, 409, "conflict");
        assertThat(repeated.headers().firstValue("Idempotency-Replayed")).as("replay header").hasValue("true");
        assertThat(sites()).as("sites").isZero();
    }

    @Test
    void shouldRefuseTheSameKeyForADifferentRequest() throws IOException, InterruptedException {
        // GIVEN
        final String key = UUID.randomUUID().toString();
        createSite(key, site("Shop", "shop.example.com"));

        // WHEN
        final HttpResponse<String> response = createSite(key, site("Blog", "blog.example.com"));

        // THEN
        assertProblem(response, 422, "idempotency_key_reused");
        assertThat(sites()).as("sites").isEqualTo(1);
    }

    @Test
    void shouldRefuseTheSameKeyOnAnotherEndpoint() throws IOException, InterruptedException {
        // GIVEN
        final String key = UUID.randomUUID().toString();
        final String siteId = json(createSite(key, site("Shop", "shop.example.com"))).get("id").asString();

        // WHEN
        final HttpResponse<String> response = send("POST", "/api/v1/sites/" + siteId + "/tracking-keys/production/rotate",
                user, key, site("Shop", "shop.example.com"));

        // THEN
        assertProblem(response, 422, "idempotency_key_reused");
    }

    @Test
    void shouldAnswerIdempotencyKeyInUseWhileTheFirstRequestIsRunning() throws IOException, InterruptedException {
        // GIVEN a claim of the same request that has not finished
        final String key = UUID.randomUUID().toString();
        final String body = site("Shop", "shop.example.com");
        final UUID userId = UUID.fromString(json(send("GET", "/api/v1/me", user, null, null)).get("id").asString());
        jdbc.update("INSERT INTO idempotency_keys (user_id, key, request_hash) VALUES (?, ?, ?)", userId, key,
                sha256("POST /api/v1/organizations/" + organization + "/sites\n" + body));

        // WHEN
        final HttpResponse<String> response = createSite(key, body);

        // THEN: a code of its own, so clients can tell it from a conflict with the data and retry
        assertProblem(response, 409, "idempotency_key_in_use");
        assertThat(sites()).as("sites").isZero();
    }

    @Test
    void shouldRunTheRequestAgainOnceTheKeyExpired() throws IOException, InterruptedException {
        // GIVEN
        final String key = UUID.randomUUID().toString();
        final String siteId = json(createSite(null, site("Shop", "shop.example.com"))).get("id").asString();
        final String path = "/api/v1/sites/" + siteId + "/tracking-keys/production/rotate";
        final String first = json(send("POST", path, user, key, null)).get("key").asString();
        assertThat(json(send("POST", path, user, key, null)).get("key").asString()).as("key of the replay").isEqualTo(first);

        // WHEN 24 hours have passed
        jdbc.update("UPDATE idempotency_keys SET expires_at = now() - interval '1 second' WHERE key = ?", key);
        final HttpResponse<String> response = send("POST", path, user, key, null);

        // THEN
        assertThat(response.statusCode()).as("status code").isEqualTo(200);
        assertThat(response.headers().firstValue("Idempotency-Replayed")).as("replay header").isEmpty();
        assertThat(json(response).get("key").asString()).as("new key").isNotEqualTo(first);
    }

    @Test
    void shouldScopeKeysToTheUser() throws IOException, InterruptedException {
        // GIVEN
        final String key = UUID.randomUUID().toString();
        createSite(key, site("Shop", "shop.example.com"));
        final String other = signedUp();
        final String otherOrganization = json(send("GET", "/api/v1/organizations", other, null, null))
                .get("data").get(0).get("id").asString();

        // WHEN
        final HttpResponse<String> response = send("POST", "/api/v1/organizations/" + otherOrganization + "/sites",
                other, key, site("Shop", "shop.example.com"));

        // THEN
        assertThat(response.statusCode()).as("status code").isEqualTo(201);
        assertThat(response.headers().firstValue("Idempotency-Replayed")).as("replay header").isEmpty();
    }

    @Test
    void shouldProcessEveryRequestWithoutAKey() throws IOException, InterruptedException {
        // WHEN
        createSite(null, site("Shop", "shop.example.com"));
        createSite(null, site("Blog", "blog.example.com"));

        // THEN
        assertThat(sites()).as("sites").isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM idempotency_keys", Integer.class)).as("stored keys").isZero();
    }

    @Test
    void shouldRejectAnInvalidKey() throws IOException, InterruptedException {
        // WHEN
        final HttpResponse<String> response = createSite("not a key", site("Shop", "shop.example.com"));

        // THEN
        assertProblem(response, 422, "validation_failed");
        assertThat(json(response).get("errors").get(0).get("pointer").asString()).as("pointer")
                .isEqualTo("#/header/Idempotency-Key");
        assertThat(sites()).as("sites").isZero();
    }

    @Test
    void shouldDeleteTheKeysWithTheUser() throws IOException, InterruptedException {
        // GIVEN
        createSite(UUID.randomUUID().toString(), site("Shop", "shop.example.com"));

        // WHEN
        jdbc.update("DELETE FROM organizations WHERE id = ?", organization);
        jdbc.update("DELETE FROM users WHERE idp_issuer = ?", TestIdentityProvider.ISSUER);

        // THEN
        assertThat(jdbc.queryForObject("SELECT count(*) FROM idempotency_keys", Integer.class)).as("stored keys").isZero();
    }

    private static byte[] sha256(final String text) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
        } catch (final NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
