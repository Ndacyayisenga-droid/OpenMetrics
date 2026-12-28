package com.openmetrics.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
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
 * Accepting the terms of service (#401) end to end, with a current version configured: {@code getMe} says what is
 * left to accept, the organization's operations answer {@code 403 terms_not_accepted} until the user accepts, and
 * {@code acceptTerms} records the version and the time. Without a version, the default, the role matrix covers that
 * nothing is asked.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = "openmetrics.terms.version=" + TermsIntegrationTests.VERSION)
class TermsIntegrationTests extends AbstractIntegrationTest {

    static final String VERSION = "2027-01-15";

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

    private String token;

    private UUID user;

    private String organization;

    @BeforeEach
    void signUp() throws IOException, InterruptedException {
        final String subject = "user-" + UUID.randomUUID();
        IDP.userinfo(subject, Map.of("sub", subject, "email", subject + "@example.com", "email_verified", true,
                "name", "Ada Lovelace"));
        token = IDP.token(subject);
        user = UUID.fromString(json(send("GET", "/api/v1/me", null)).get("id").asString());
        organization = "/api/v1/organizations/" + json(send("GET", "/api/v1/organizations", null))
                .get("data").get(0).get("id").asString();
    }

    @AfterEach
    void deleteUsers() {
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

    @Test
    void shouldAskANewUserToAcceptTheCurrentVersion() throws IOException, InterruptedException {
        // WHEN
        final JsonNode me = json(send("GET", "/api/v1/me", null));

        // THEN
        assertThat(me.get("terms").get("version").asString()).isEqualTo(VERSION);
        assertThat(me.get("terms").get("accepted_at").isNull()).as("accepted_at is null").isTrue();
    }

    @Test
    void shouldRefuseTheOrganizationsOperationsUntilTheUserAccepts() throws IOException, InterruptedException {
        // WHEN
        final List<HttpResponse<String>> refused = List.of(
                send("GET", organization + "/sites", null),
                send("GET", organization + "/members", null),
                send("POST", organization + "/sites", JSON.writeValueAsString(Map.of("name", "Shop",
                        "timezone", "Europe/Berlin", "hostnames", List.of("shop-" + user + ".example.com")))));

        // THEN
        for (final HttpResponse<String> response : refused) {
            assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(403);
            assertThat(json(response).get("code").asString()).as("reason code").isEqualTo("terms_not_accepted");
        }
        assertThat(send("GET", organization, null).statusCode()).as("reading the organization").isEqualTo(200);
        assertThat(send("GET", "/api/v1/organizations", null).statusCode()).as("listing organizations").isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sites s JOIN memberships m"
                + " ON m.organization_id = s.organization_id WHERE m.user_id = ?", Integer.class, user))
                .as("sites created").isZero();
    }

    @Test
    void shouldRecordTheAcceptanceAndLetTheUserIn() throws IOException, InterruptedException {
        // WHEN
        final HttpResponse<String> accepted = send("POST", "/api/v1/me/terms", "{\"version\":\"" + VERSION + "\"}");

        // THEN
        assertThat(accepted.statusCode()).as("status code (%s)", accepted.body()).isEqualTo(200);
        final String acceptedAt = json(accepted).get("terms").get("accepted_at").asString();
        assertThat(acceptedAt).isNotBlank();
        assertThat(json(send("GET", "/api/v1/me", null)).get("terms").get("accepted_at").asString())
                .as("accepted_at in getMe").isEqualTo(acceptedAt);
        assertThat(send("GET", organization + "/sites", null).statusCode()).as("listing sites").isEqualTo(200);
        assertThat(jdbc.queryForList("SELECT version FROM terms_acceptances WHERE user_id = ?", String.class, user))
                .containsExactly(VERSION);

        // WHEN the user accepts again
        final HttpResponse<String> again = send("POST", "/api/v1/me/terms", "{\"version\":\" " + VERSION + " \"}");

        // THEN the first time is kept
        assertThat(again.statusCode()).as("status code (%s)", again.body()).isEqualTo(200);
        assertThat(json(again).get("terms").get("accepted_at").asString()).isEqualTo(acceptedAt);
    }

    @Test
    void shouldRefuseAnotherVersion() throws IOException, InterruptedException {
        // GIVEN the user accepted an earlier version
        jdbc.update("INSERT INTO terms_acceptances (user_id, version) VALUES (?, '2026-06-01')", user);

        // WHEN
        final HttpResponse<String> outdated = send("POST", "/api/v1/me/terms", "{\"version\":\"2026-06-01\"}");

        // THEN
        assertThat(outdated.statusCode()).as("status code (%s)", outdated.body()).isEqualTo(409);
        assertThat(json(outdated).get("code").asString()).isEqualTo("conflict");
        assertThat(json(outdated).get("detail").asString()).contains("no longer the current version");
        assertThat(send("GET", organization + "/sites", null).statusCode())
                .as("an earlier version does not count").isEqualTo(403);
        assertThat(json(send("GET", "/api/v1/me", null)).get("terms").get("accepted_at").isNull()).isTrue();
    }

    @Test
    void shouldValidateTheBody() throws IOException, InterruptedException {
        // WHEN
        final HttpResponse<String> empty = send("POST", "/api/v1/me/terms", "{\"version\":\"\"}");
        final HttpResponse<String> extra = send("POST", "/api/v1/me/terms",
                "{\"version\":\"" + VERSION + "\",\"accepted_at\":\"2020-01-01T00:00:00Z\"}");

        // THEN
        assertThat(empty.statusCode()).as("status code (%s)", empty.body()).isEqualTo(422);
        assertThat(extra.statusCode()).as("status code (%s)", extra.body()).isIn(400, 422);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM terms_acceptances WHERE user_id = ?", Integer.class, user))
                .isZero();
    }

    private HttpResponse<String> send(final String method, final String path, final @Nullable String body)
            throws IOException, InterruptedException {
        final HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + token)
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body))
                .build();
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        }
    }

    private static JsonNode json(final HttpResponse<String> response) {
        return JSON.readTree(response.body());
    }
}
