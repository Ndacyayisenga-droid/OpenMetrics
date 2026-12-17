package com.openmetrics.stats;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.ClickHouse;
import com.openmetrics.identity.TestIdentityProvider;
import com.openmetrics.sites.FirstEvents;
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
import javax.sql.DataSource;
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
 * {@code GET /api/v1/sites/{site_id}/installation} end to end: a new site waits for events, accepted events in the
 * last 24 hours mean it is receiving, older ones mean no recent events; other environments do not count, and the
 * site of another organization does not exist for the user.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class InstallationIntegrationTests extends AbstractIntegrationTest {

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
    @ClickHouse
    private DataSource clickHouseDataSource;

    private JdbcTemplate clickHouse;

    @Autowired
    private FirstEvents firstEvents;

    private String user;

    private String site;

    @BeforeEach
    void signUpWithASite() throws IOException, InterruptedException {
        clickHouse = new JdbcTemplate(clickHouseDataSource);
        user = signedUp();
        final String organization = json(send("/api/v1/organizations", user)).get("data").get(0).get("id").asString();
        final HttpRequest request = HttpRequest.newBuilder(
                        URI.create("http://localhost:" + port + "/api/v1/organizations/" + organization + "/sites"))
                .header("Authorization", "Bearer " + user)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(Map.of("name", "Shop",
                        "timezone", "Europe/Berlin", "hostnames", List.of("shop.example.com")))))
                .build();
        try (HttpClient client = HttpClient.newHttpClient()) {
            site = json(client.send(request, HttpResponse.BodyHandlers.ofString())).get("id").asString();
        }
    }

    @AfterEach
    void deleteUsersAndTheirData() {
        clickHouse.update("DELETE FROM events WHERE site_id = ?", site);
        final List<UUID> users = jdbc.queryForList("SELECT id FROM users WHERE idp_issuer = ?", UUID.class,
                TestIdentityProvider.ISSUER);
        for (final UUID id : users) {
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

    private HttpResponse<String> send(final String path, final String token) throws IOException, InterruptedException {
        final HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Authorization", "Bearer " + token)
                .GET()
                .build();
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        }
    }

    private static JsonNode json(final HttpResponse<String> response) {
        return JSON.readTree(response.body());
    }

    private JsonNode installation() throws IOException, InterruptedException {
        final HttpResponse<String> response = send("/api/v1/sites/" + site + "/installation", user);
        assertThat(response.statusCode()).as("status code").isEqualTo(200);
        return json(response);
    }

    /** Stores an accepted event received the given time ago. */
    private void event(final String environment, final Duration ago) {
        clickHouse.update("""
                INSERT INTO events (site_id, environment, local_date, timestamp, received_at, event_id, name, visitor_id,
                    hostname, pathname, validation_status, is_bot, ingest_version)
                VALUES (?, ?, toDate(now64(3) - toIntervalSecond(?)), now64(3) - toIntervalSecond(?),
                    now64(3) - toIntervalSecond(?), generateUUIDv7(), 'pageview', 42, 'shop.example.com', '/',
                    'unvalidated', false, '0.1.0')
                """, site, environment, ago.toSeconds(), ago.toSeconds(), ago.toSeconds());
    }

    private static @Nullable Instant instant(final JsonNode node) {
        return node.isNull() ? null : OffsetDateTime.parse(node.asString()).toInstant();
    }

    @Test
    void shouldWaitForEventsOfANewSite() throws IOException, InterruptedException {
        // WHEN
        final JsonNode installation = installation();

        // THEN
        assertThat(installation.get("status").asString()).as("status").isEqualTo("waiting_for_events");
        assertThat(installation.get("first_event_at").isNull()).as("first event is null").isTrue();
        assertThat(installation.get("last_event_at").isNull()).as("last event is null").isTrue();
        assertThat(installation.get("events_last_24_hours").asInt()).as("events in the last 24 hours").isZero();
        assertThat(instant(installation.get("checked_at"))).as("checked at")
                .isBetween(Instant.now().minusSeconds(60), Instant.now().plusSeconds(5));
    }

    @Test
    void shouldReportReceivingWithEventsOfTheLastDay() throws IOException, InterruptedException {
        // GIVEN
        event("production", Duration.ofDays(3));
        event("production", Duration.ofHours(2));
        event("production", Duration.ofMinutes(1));

        // WHEN
        final JsonNode installation = installation();

        // THEN
        assertThat(installation.get("status").asString()).as("status").isEqualTo("receiving");
        assertThat(installation.get("events_last_24_hours").asInt()).as("events in the last 24 hours").isEqualTo(2);
        assertThat(instant(installation.get("first_event_at"))).as("first event")
                .isBetween(Instant.now().minus(Duration.ofDays(3)).minusSeconds(60), Instant.now().minus(Duration.ofDays(3)).plusSeconds(60));
        assertThat(instant(installation.get("last_event_at"))).as("last event")
                .isBetween(Instant.now().minusSeconds(180), Instant.now());
    }

    @Test
    void shouldReportNoRecentEventsAfterADayWithoutEvents() throws IOException, InterruptedException {
        // GIVEN
        event("production", Duration.ofDays(2));

        // WHEN
        final JsonNode installation = installation();

        // THEN
        assertThat(installation.get("status").asString()).as("status").isEqualTo("no_recent_events");
        assertThat(installation.get("events_last_24_hours").asInt()).as("events in the last 24 hours").isZero();
    }

    @Test
    void shouldCountOnlyTheProductionEnvironment() throws IOException, InterruptedException {
        // GIVEN
        event("staging", Duration.ofMinutes(1));

        // WHEN
        final JsonNode installation = installation();

        // THEN
        assertThat(installation.get("status").asString()).as("status").isEqualTo("waiting_for_events");
    }

    @Test
    void shouldHideTheSiteFromOtherUsers() throws IOException, InterruptedException {
        // WHEN
        final HttpResponse<String> response = send("/api/v1/sites/" + site + "/installation", signedUp());

        // THEN
        assertThat(response.statusCode()).as("status code").isEqualTo(404);
        assertThat(json(response).get("code").asString()).as("reason code").isEqualTo("not_found");
    }

    private UUID production() {
        return jdbc.queryForObject("SELECT id FROM environments WHERE site_id = ?::uuid AND name = 'production'",
                UUID.class, site);
    }

    /** Adds an event name to ingest's catalogue, as its flush does for a name's first stored event. */
    private void catalogued(final String name, final Instant firstSeenAt) {
        jdbc.update("""
                INSERT INTO observed_event_names (environment_id, event_name, first_seen_at, last_seen_at)
                VALUES (?, ?, ?, ?)
                """, production(), name, java.sql.Timestamp.from(firstSeenAt), java.sql.Timestamp.from(firstSeenAt));
    }

    @Test
    void shouldRecordTheFirstEventWhenIngestCataloguesTheFirstEventName() throws IOException, InterruptedException {
        // GIVEN
        final Instant first = Instant.parse("2026-12-18T09:00:00Z");
        assertThat(firstEvents.of(UUID.fromString(site))).as("first event before any").isEmpty();

        // WHEN
        catalogued("pageview", first);
        catalogued("signup", first.plusSeconds(600));

        // THEN
        assertThat(firstEvents.of(UUID.fromString(site))).as("recorded first event").contains(first);
        // The events are gone (retention), the recorded first event stays.
        final JsonNode installation = installation();
        assertThat(installation.get("status").asString()).as("status").isEqualTo("no_recent_events");
        assertThat(instant(installation.get("first_event_at"))).as("first event").isEqualTo(first);
    }

    @Test
    void shouldMoveTheFirstEventToAnEarlierNameOfTheSameFlush() {
        // GIVEN
        final Instant first = Instant.parse("2026-12-18T09:00:00Z");
        catalogued("signup", first.plusSeconds(4));

        // WHEN
        catalogued("pageview", first);

        // THEN
        assertThat(firstEvents.of(UUID.fromString(site))).as("recorded first event").contains(first);
    }
}
