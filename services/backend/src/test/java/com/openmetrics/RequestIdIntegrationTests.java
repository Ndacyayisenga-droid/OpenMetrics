package com.openmetrics;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.identity.TestIdentityProvider;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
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
 * Every response carries an {@code X-Request-Id}, and problem details and audit records repeat it
 * ({@link RequestIds}, contracts/reason-codes.md).
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class RequestIdIntegrationTests extends AbstractIntegrationTest {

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

    @AfterEach
    void deleteUsersAndTheirData() {
        final List<UUID> users = jdbc.queryForList("SELECT id FROM users WHERE idp_issuer = ?", UUID.class,
                TestIdentityProvider.ISSUER);
        for (final UUID user : users) {
            jdbc.update("DELETE FROM audit_log WHERE actor_id = ?", user);
            jdbc.update("""
                    DELETE FROM organizations WHERE id IN (SELECT organization_id FROM memberships WHERE user_id = ?)
                    """, user);
        }
        jdbc.update("DELETE FROM users WHERE idp_issuer = ?", TestIdentityProvider.ISSUER);
    }

    @Test
    void shouldSendADifferentRequestIdWithEveryResponse() throws IOException, InterruptedException {
        // WHEN
        final HttpResponse<String> first = send("GET", "/actuator/health", null, null);
        final HttpResponse<String> second = send("GET", "/actuator/health", null, null);

        // THEN
        assertThat(first.statusCode()).as("status code").isEqualTo(200);
        assertThat(requestId(first)).as("request id").hasSizeBetween(1, 64);
        assertThat(requestId(second)).as("request id of the second request").isNotEqualTo(requestId(first));
    }

    @Test
    void shouldIgnoreARequestIdSentByTheClient() throws IOException, InterruptedException {
        // WHEN
        final HttpResponse<String> response = send("GET", "/actuator/health", null, null, "chosen-by-the-client");

        // THEN
        assertThat(requestId(response)).as("request id").isNotEqualTo("chosen-by-the-client");
    }

    @Test
    void shouldRepeatTheRequestIdInARefusalOfTheSecurityChain() throws IOException, InterruptedException {
        // WHEN
        final HttpResponse<String> response = send("GET", "/api/v1/me", null, null);

        // THEN
        assertThat(response.statusCode()).as("status code").isEqualTo(401);
        assertThat(json(response).get("request_id").asString()).as("request_id").isEqualTo(requestId(response));
    }

    @Test
    void shouldRepeatTheRequestIdInAProblemOfAnEndpoint() throws IOException, InterruptedException {
        // GIVEN
        final String token = signedUp();

        // WHEN
        final HttpResponse<String> response = send("GET", "/api/v1/sites/" + UUID.randomUUID(), token, null);

        // THEN
        assertThat(response.statusCode()).as("status code").isEqualTo(404);
        assertThat(json(response).get("code").asString()).as("reason code").isEqualTo("not_found");
        assertThat(json(response).get("request_id").asString()).as("request_id").isEqualTo(requestId(response));
    }

    @Test
    void shouldAnswerAPathWithoutEndpointWithAProblem() throws IOException, InterruptedException {
        // GIVEN
        final String token = signedUp();

        // WHEN
        final HttpResponse<String> response = send("GET", "/api/v1/no-such-endpoint", token, null);

        // THEN
        assertThat(response.statusCode()).as("status code").isEqualTo(404);
        assertThat(response.headers().firstValue("Content-Type")).as("content type")
                .hasValue("application/problem+json");
        assertThat(json(response).get("code").asString()).as("reason code").isEqualTo("unknown_endpoint");
        assertThat(json(response).get("request_id").asString()).as("request_id").isEqualTo(requestId(response));
    }

    @Test
    void shouldRecordTheRequestIdInTheAuditLog() throws IOException, InterruptedException {
        // GIVEN
        final String token = signedUp();
        final String organization = json(send("GET", "/api/v1/organizations", token, null))
                .get("data").get(0).get("id").asString();

        final HttpResponse<String> created = send("POST", "/api/v1/organizations/" + organization + "/sites", token,
                JSON.writeValueAsString(Map.of("name", "Shop", "timezone", "Europe/Berlin",
                        "hostnames", List.of("shop.example.com"))));
        final String site = json(created).get("id").asString();

        // WHEN
        final HttpResponse<String> rotated = send("POST", "/api/v1/sites/" + site + "/tracking-keys/production/rotate",
                token, null);

        // THEN
        assertThat(rotated.statusCode()).as("status code of rotating the key").isEqualTo(200);
        final List<String> recorded = jdbc.queryForList("""
                SELECT action || ' ' || request_id FROM audit_log WHERE target_id = ? ORDER BY occurred_at
                """, String.class, UUID.fromString(site));
        assertThat(recorded).as("request ids of the site's audit records, per action")
                .containsExactly("site.created " + requestId(created), "tracking_key.rotated " + requestId(rotated));
    }

    /** Registers a verified user with the test provider and returns an access token for them. */
    private static String signedUp() {
        final String subject = "user-" + UUID.randomUUID();
        IDP.userinfo(subject, Map.of("sub", subject, "email", subject + "@example.com", "email_verified", true,
                "name", "Ada Lovelace"));
        return IDP.token(subject);
    }

    private HttpResponse<String> send(final String method, final String path, final @Nullable String token,
            final @Nullable String body) throws IOException, InterruptedException {
        return send(method, path, token, body, null);
    }

    private HttpResponse<String> send(final String method, final String path, final @Nullable String token,
            final @Nullable String body, final @Nullable String clientRequestId)
            throws IOException, InterruptedException {
        final HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        if (clientRequestId != null) {
            request.header(RequestIds.HEADER, clientRequestId);
        }
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        }
    }

    private static String requestId(final HttpResponse<String> response) {
        return response.headers().firstValue(RequestIds.HEADER).orElseThrow(
                () -> new AssertionError("no " + RequestIds.HEADER + " header"));
    }

    private static JsonNode json(final HttpResponse<String> response) {
        return JSON.readTree(response.body());
    }
}
