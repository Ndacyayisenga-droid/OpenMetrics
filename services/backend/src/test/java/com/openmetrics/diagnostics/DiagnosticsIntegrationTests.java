package com.openmetrics.diagnostics;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.identity.TestIdentityProvider;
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
 * Diagnostics end to end: events sent to the tracking endpoint with a site's key, rejected or stored with a warning,
 * and read back through {@code GET /api/v1/sites/{site_id}/diagnostics} within seconds.
 *
 * <p>Requests commit in the server's threads, so the users of the test provider and everything they created are
 * deleted after each test. Diagnostics stay in ClickHouse under the deleted site's ID, which no other test uses.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class DiagnosticsIntegrationTests extends AbstractIntegrationTest {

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
    private DiagnosticsRepository repository;

    private String owner;

    private UUID organization;

    private String site;

    /** The production tracking key of {@link #site}. */
    private String key;

    @BeforeEach
    void signUpOwnerWithASite() throws IOException, InterruptedException {
        owner = signedUp("Ada Lovelace");
        organization = UUID.fromString(json(send("GET", "/api/v1/organizations", owner, null))
                .get("data").get(0).get("id").asString());
        final HttpResponse<String> created = send("POST", "/api/v1/organizations/" + organization + "/sites", owner,
                JSON.writeValueAsString(Map.of("name", "Example", "timezone", "Europe/Berlin",
                        "hostnames", List.of("example.com"))));
        assertThat(created.statusCode()).as("status code of creating the site").isEqualTo(201);
        site = json(created).get("id").asString();
        key = json(send("GET", "/api/v1/sites/" + site + "/tracking-keys", owner, null)).get("data").get(0)
                .get("key").asString();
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

    private static String signedUp(final String name) {
        final String subject = "user-" + UUID.randomUUID();
        IDP.userinfo(subject, Map.of("sub", subject, "email", subject + "@example.com", "email_verified", true,
                "name", name));
        return IDP.token(subject);
    }

    private HttpResponse<String> send(final String method, final String path, final @Nullable String token,
            final @Nullable String body) throws IOException, InterruptedException {
        final HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        }
    }

    private HttpResponse<String> track(final String trackingKey, final String... events)
            throws IOException, InterruptedException {
        final HttpRequest request = HttpRequest.newBuilder(
                        URI.create("http://localhost:" + port + "/t/v1/events?key=" + trackingKey))
                .header("Content-Type", "text/plain")
                .header("Origin", "https://example.com")
                .POST(HttpRequest.BodyPublishers.ofString("{\"events\":[" + String.join(",", events) + "]}"))
                .build();
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        }
    }

    private static JsonNode json(final HttpResponse<String> response) {
        return JSON.readTree(response.body());
    }

    private static String eventId() {
        final String random = UUID.randomUUID().toString();
        return "0193b9e2-6c1d-7" + random.substring(15, 18) + "-a" + random.substring(20);
    }

    private static String event(final String id, final String name, final String members) {
        return "{\"event_id\":\"" + id + "\",\"name\":\"" + name + "\"" + (members.isEmpty() ? "" : "," + members)
                + "}";
    }

    /** Reads the diagnostics until {@code count} are listed, for at most ten seconds. */
    private JsonNode diagnostics(final String query, final int count) throws IOException, InterruptedException {
        final Instant deadline = Instant.now().plus(Duration.ofSeconds(10));
        while (true) {
            final HttpResponse<String> response = send("GET", "/api/v1/sites/" + site + "/diagnostics" + query, owner,
                    null);
            assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
            final JsonNode page = json(response);
            if (page.get("data").size() >= count || Instant.now().isAfter(deadline)) {
                return page;
            }
            Thread.sleep(200);
        }
    }

    @Test
    void shouldListRejectedAndWarnedEventsWithinSeconds() throws IOException, InterruptedException {
        // GIVEN
        final String rejected = eventId();
        final String warned = eventId();

        // WHEN: one valid, one rejected and one truncated event
        final HttpResponse<String> response = track(key,
                event(eventId(), "pageview", "\"url\":\"https://example.com/\""),
                event(rejected, "pageview", "\"url\":\"https://other.example.org/signup?email=ada@example.com\""),
                event(warned, "search", "\"properties\":{\"query\":\"" + "q".repeat(1_100) + "\"}"));

        // THEN
        assertThat(response.statusCode()).as(response.body()).isEqualTo(202);
        final JsonNode data = diagnostics("", 2).get("data");
        assertThat(data).hasSize(2);
        final JsonNode byRejected = data.get(0).get("outcome").asString().equals("rejected") ? data.get(0) : data.get(1);
        final JsonNode byWarned = byRejected == data.get(0) ? data.get(1) : data.get(0);
        assertThat(byRejected.get("code").asString()).isEqualTo("hostname_not_allowed");
        assertThat(byRejected.get("event_index").asInt()).isEqualTo(1);
        assertThat(byRejected.get("event_id").asString()).isEqualTo(rejected);
        assertThat(byRejected.get("event_name").asString()).isEqualTo("pageview");
        assertThat(byRejected.get("pointer").asString()).isEqualTo("/events/1/url");
        assertThat(byRejected.get("environment").asString()).isEqualTo("production");
        assertThat(JSON.readTree(byRejected.get("payload").asString()).get("url").asString())
                .as("url without its query").isEqualTo("https://other.example.org/signup");
        assertThat(byRejected.get("payload").asString()).doesNotContain("ada@example.com");
        assertThat(OffsetDateTime.parse(byRejected.get("received_at").asString()))
                .isAfter(OffsetDateTime.now().minusMinutes(1));
        assertThat(byWarned.get("outcome").asString()).isEqualTo("warned");
        assertThat(byWarned.get("code").asString()).isEqualTo("value_truncated");
        assertThat(byWarned.get("event_id").asString()).isEqualTo(warned);
        assertThat(byWarned.get("payload").asString()).hasSize(1_024);
    }

    @Test
    void shouldRecordARequestWhoseEventsAreAllRejected() throws IOException, InterruptedException {
        // WHEN
        final HttpResponse<String> response = track(key, event("not-a-uuid", "signup", ""));

        // THEN
        assertThat(response.statusCode()).as(response.body()).isEqualTo(422);
        final JsonNode data = diagnostics("", 1).get("data");
        assertThat(data).hasSize(1);
        assertThat(data.get(0).get("code").asString()).isEqualTo("invalid_event_id");
        assertThat(data.get(0).get("event_id").asString()).isEqualTo("not-a-uuid");
    }

    @Test
    void shouldReturnNullForMembersAnEventDidNotHave() throws IOException, InterruptedException {
        // WHEN: an event without event_id and name
        final HttpResponse<String> response = track(key, "{\"url\":\"https://example.com/\"}");

        // THEN
        assertThat(response.statusCode()).as(response.body()).isEqualTo(422);
        final JsonNode diagnostic = diagnostics("", 1).get("data").get(0);
        assertThat(diagnostic.get("event_id").isNull()).as("event_id is null").isTrue();
        assertThat(diagnostic.get("event_name").isNull()).as("event_name is null").isTrue();
        assertThat(diagnostic.get("pointer").isNull()).as("pointer").isFalse();
    }

    @Test
    void shouldFilterByOutcomeCodeAndEventName() throws IOException, InterruptedException {
        // GIVEN
        track(key, event(eventId(), "pageview", "\"url\":\"https://other.example.org/\""),
                event(eventId(), "search", "\"properties\":{\"query\":\"" + "q".repeat(1_100) + "\"}"),
                event(eventId(), "signup", "\"url\":\"https://other.example.org/\""));
        diagnostics("", 3);

        // WHEN / THEN
        assertThat(diagnostics("?outcome=warned", 1).get("data")).hasSize(1);
        assertThat(diagnostics("?outcome=rejected", 2).get("data")).hasSize(2);
        assertThat(diagnostics("?code=hostname_not_allowed", 2).get("data")).hasSize(2);
        assertThat(diagnostics("?code=value_truncated&outcome=rejected", 0).get("data")).isEmpty();
        assertThat(diagnostics("?event_name=signup", 1).get("data").get(0).get("event_name").asString())
                .isEqualTo("signup");
        assertThat(send("GET", "/api/v1/sites/" + site + "/diagnostics?outcome=dropped", owner, null).statusCode())
                .isEqualTo(422);
    }

    @Test
    void shouldKeepEnvironmentsApart() throws IOException, InterruptedException {
        // GIVEN
        final String staging = json(send("POST", "/api/v1/sites/" + site + "/environments", owner,
                "{\"name\":\"staging\"}")).get("key").asString();

        // WHEN
        track(staging, event(eventId(), "pageview", "\"url\":\"https://other.example.org/\""));

        // THEN
        assertThat(diagnostics("?environment=staging", 1).get("data").get(0).get("environment").asString())
                .isEqualTo("staging");
        assertThat(diagnostics("", 0).get("data")).as("production").isEmpty();
        assertThat(send("GET", "/api/v1/sites/" + site + "/diagnostics?environment=preview", owner, null)
                .statusCode()).isEqualTo(404);
    }

    @Test
    void shouldPageNewestFirst() throws IOException, InterruptedException {
        // GIVEN: three requests with one rejected event each
        for (int i = 0; i < 3; i++) {
            track(key, event(eventId(), "step" + i, "\"url\":\"https://other.example.org/\""));
            Thread.sleep(5);
        }
        diagnostics("", 3);

        // WHEN
        final JsonNode first = diagnostics("?limit=2", 2);
        final JsonNode second = diagnostics("?limit=2&cursor=" + first.get("next_cursor").asString(), 1);

        // THEN
        assertThat(first.get("data").valueStream().map(entry -> entry.get("event_name").asString()))
                .containsExactly("step2", "step1");
        assertThat(second.get("data").valueStream().map(entry -> entry.get("event_name").asString()))
                .containsExactly("step0");
        assertThat(second.get("next_cursor").isNull()).isTrue();
    }

    @Test
    void shouldLeaveOutDiagnosticsReceivedBeforeTheRetentionPeriod() throws IOException, InterruptedException {
        // GIVEN: a rejected event (ClickHouse drops rows that are already expired when inserted, so the cut-off is
        // moved instead of the row)
        track(key, event(eventId(), "pageview", "\"url\":\"https://other.example.org/\""));
        diagnostics("", 1);
        final DiagnosticsRepository.Filter filter = new DiagnosticsRepository.Filter("production", null, null, null);

        // WHEN
        final int before = repository.list(UUID.fromString(site), filter, null, 10, Instant.now().minusSeconds(60))
                .size();
        final int after = repository.list(UUID.fromString(site), filter, null, 10, Instant.now().plusSeconds(60))
                .size();

        // THEN
        assertThat(before).as("received within the period").isEqualTo(1);
        assertThat(after).as("received before the period").isZero();
    }

    @Test
    void shouldLetAViewerRead() throws IOException, InterruptedException {
        // GIVEN
        final String viewer = signedUp("Grace Hopper");
        final UUID user = UUID.fromString(json(send("GET", "/api/v1/me", viewer, null)).get("id").asString());
        jdbc.update("INSERT INTO memberships (organization_id, user_id, role) VALUES (?, ?, 'viewer')", organization,
                user);

        // WHEN / THEN
        assertThat(send("GET", "/api/v1/sites/" + site + "/diagnostics", viewer, null).statusCode()).isEqualTo(200);
        assertThat(send("GET", "/api/v1/sites/" + site + "/diagnostics", signedUp("Mallory"), null).statusCode())
                .isEqualTo(404);
    }
}
