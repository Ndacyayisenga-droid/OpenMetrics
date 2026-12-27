package com.openmetrics.diagnostics;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.ClickHouse;
import com.openmetrics.identity.TestIdentityProvider;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;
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
 * Traffic spike flags end to end: events written to ClickHouse as ingest writes them, read back through
 * {@code GET /api/v1/sites/{site_id}/traffic-spikes}, and a flagged day removed with a data deletion request for its
 * date. The site's timezone is Europe/Berlin, so local dates and hours differ from UTC ones.
 *
 * <p>Requests commit in the server's threads, so the users of the test provider and everything they created are
 * deleted after each test. Rows stay in ClickHouse under the deleted site's ID, which no other test uses.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class TrafficSpikesIntegrationTests extends AbstractIntegrationTest {

    private static final TestIdentityProvider IDP = new TestIdentityProvider();

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")
            .withZone(ZoneOffset.UTC);

    private static final Duration WAIT = Duration.ofSeconds(60);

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

    private String owner;

    private UUID site;

    /** Today in the site's timezone. */
    private LocalDate today;

    @BeforeEach
    void signUpOwnerWithASite() throws IOException, InterruptedException {
        clickHouse = new JdbcTemplate(clickHouseDataSource);
        owner = signedUp("Ada Lovelace");
        final UUID organization = UUID.fromString(json(send("GET", "/api/v1/organizations", owner, null))
                .get("data").get(0).get("id").asString());
        final HttpResponse<String> created = send("POST", "/api/v1/organizations/" + organization + "/sites", owner,
                JSON.writeValueAsString(Map.of("name", "Example", "timezone", BERLIN.getId(), "hostnames",
                        List.of("example.com"))));
        assertThat(created.statusCode()).as("status code of creating the site").isEqualTo(201);
        site = UUID.fromString(json(created).get("id").asString());
        jdbc.update("INSERT INTO environments (site_id, name, validation_mode) VALUES (?, 'staging', 'off')", site);
        today = LocalDate.now(BERLIN);
    }

    @AfterEach
    void deleteUsersAndTheirData() {
        final List<UUID> users = jdbc.queryForList("SELECT id FROM users WHERE idp_issuer = ?", UUID.class,
                TestIdentityProvider.ISSUER);
        for (final UUID user : users) {
            jdbc.update("""
                    DELETE FROM jobs WHERE key IN (
                        SELECT prefix || r.id FROM deletion_requests r,
                            unnest(ARRAY['data-deletion-hide:', 'rollup-rebuild:']) AS prefix
                        WHERE r.requested_by = ?)
                    """, user);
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

    @Test
    void shouldFlagABurstWithItsPeakHourInTheSiteTimezone() throws IOException, InterruptedException {
        // GIVEN 300 events a day around noon, and on one day 1200 more at 03:30 and 5000 bot events; and a burst on
        // the first date checked, whose usual events are those of the days before the range
        final LocalDate burst = today.minusDays(3);
        steady("production", 300);
        stored("production", burst, 3, 1200, false);
        stored("production", burst.minusDays(1), 4, 5000, true);
        stored("production", today.minusDays(29), 12, 1500, false);

        // WHEN
        final JsonNode spikes = spikes("");

        // THEN
        assertThat(spikes.get("environment").asString()).as("environment").isEqualTo("production");
        assertThat(spikes.get("timezone").asString()).as("timezone").isEqualTo("Europe/Berlin");
        assertThat(spikes.get("from").asString()).as("first date").isEqualTo(today.minusDays(29).toString());
        assertThat(spikes.get("to").asString()).as("last date").isEqualTo(today.toString());
        assertThat(spikes.get("spikes").size()).as("flagged days of %s", spikes).isEqualTo(2);
        assertThat(spikes.get("spikes").get(0).get("date").asString()).as("first flagged date")
                .isEqualTo(today.minusDays(29).toString());
        assertThat(spikes.get("spikes").get(0).get("ratio").asDouble()).as("its ratio").isEqualTo(6.0);
        final JsonNode spike = spikes.get("spikes").get(1);
        assertThat(spike.get("date").asString()).as("date").isEqualTo(burst.toString());
        assertThat(spike.get("events").asLong()).as("events").isEqualTo(1500);
        assertThat(spike.get("expected").asLong()).as("expected events").isEqualTo(300);
        assertThat(spike.get("ratio").asDouble()).as("ratio").isEqualTo(5.0);
        assertThat(spike.get("peak_hour").asInt()).as("local peak hour").isEqualTo(3);
        assertThat(spike.get("peak_hour_events").asLong()).as("events of the peak hour").isEqualTo(1200);
    }

    @Test
    void shouldNotFlagABusyDayOfTheWeek() throws IOException, InterruptedException {
        // GIVEN 300 events a day, and 1800 every Saturday
        for (int back = 1; back <= 60; back++) {
            final LocalDate day = today.minusDays(back);
            stored("production", day, 12, day.getDayOfWeek() == DayOfWeek.SATURDAY ? 1800 : 300, false);
        }

        // WHEN
        final JsonNode spikes = spikes("?days=90");

        // THEN
        assertThat(spikes.get("from").asString()).as("first date").isEqualTo(today.minusDays(89).toString());
        assertThat(spikes.get("spikes").size()).as("flagged days of %s", spikes).isZero();
    }

    @Test
    void shouldFlagOnlyTheEnvironmentAsked() throws IOException, InterruptedException {
        // GIVEN a burst in staging only
        steady("production", 300);
        steady("staging", 300);
        stored("staging", today.minusDays(5), 14, 2000, false);

        // WHEN
        final JsonNode production = spikes("");
        final JsonNode staging = spikes("?environment=staging&days=7");

        // THEN
        assertThat(production.get("spikes").size()).as("flagged days of production").isZero();
        assertThat(staging.get("spikes").size()).as("flagged days of staging").isEqualTo(1);
        assertThat(staging.get("spikes").get(0).get("date").asString()).as("date")
                .isEqualTo(today.minusDays(5).toString());
    }

    @Test
    void shouldRefuseUnknownEnvironmentsRangesAndStrangers() throws IOException, InterruptedException {
        // WHEN
        final HttpResponse<String> unknown = send("GET", path("?environment=preview"), owner, null);
        final HttpResponse<String> tooLong = send("GET", path("?days=91"), owner, null);
        final HttpResponse<String> stranger = send("GET", path(""), signedUp("Grace Hopper"), null);

        // THEN
        assertThat(unknown.statusCode()).as("status code of %s", unknown.body()).isEqualTo(404);
        assertThat(tooLong.statusCode()).as("status code of %s", tooLong.body()).isEqualTo(422);
        assertThat(stranger.statusCode()).as("status code of %s", stranger.body()).isEqualTo(404);
    }

    @Test
    void shouldRemoveTheFlagWhenTheFlaggedDateIsDeleted() throws IOException, InterruptedException {
        // GIVEN a flagged day
        final LocalDate burst = today.minusDays(2);
        steady("production", 300);
        stored("production", burst, 23, 3000, false);
        final JsonNode spike = spikes("").get("spikes").get(0);

        // WHEN a deletion request is made for exactly the flagged date
        final HttpResponse<String> requested = send("POST", "/api/v1/sites/" + site + "/deletion-requests", owner,
                JSON.writeValueAsString(Map.of("environment", "production", "from", spike.get("date").asString(),
                        "to", spike.get("date").asString())));

        // THEN the day's events are hidden, and only that day's
        assertThat(requested.statusCode()).as("status code of %s", requested.body()).isEqualTo(202);
        // The flag can go while the delete is still hiding the day's last parts, so wait for both.
        await("the flag and the day's events are gone", () -> {
            try {
                return spikes("").get("spikes").isEmpty() && events(burst) == 0;
            } catch (final IOException | InterruptedException exception) {
                throw new AssertionError(exception);
            }
        });
        assertThat(events(burst.minusDays(1))).as("events of the date before").isEqualTo(300);
        assertThat(events(burst.plusDays(1))).as("events of the date after").isEqualTo(300);
    }

    /** The given events at noon on each of the 40 days before today. */
    private void steady(final String environment, final int perDay) {
        for (int back = 1; back <= 40; back++) {
            stored(environment, today.minusDays(back), 12, perDay, false);
        }
    }

    /** Stores events as ingest does, received at half past an hour of a local date. */
    private void stored(final String environment, final LocalDate day, final int hour, final int count,
            final boolean bot) {
        final Instant receivedAt = day.atTime(hour, 30).atZone(BERLIN).toInstant();
        clickHouse.update("""
                INSERT INTO events (site_id, environment, local_date, timestamp, received_at, event_id, name, is_bot,
                    validation_status, ingest_version)
                SELECT toUUID(?), ?, toDate(?), toDateTime64(?, 3, 'UTC'), toDateTime64(?, 3, 'UTC'), generateUUIDv4(),
                    'pageview', ?, 'valid', 'test'
                FROM numbers(?)
                """, site.toString(), environment, day.toString(), TIMESTAMP.format(receivedAt),
                TIMESTAMP.format(receivedAt), bot, count);
    }

    private long events(final LocalDate day) {
        final Long count = clickHouse.queryForObject("""
                SELECT count() FROM events WHERE site_id = toUUID(?) AND environment = 'production'
                  AND local_date = toDate(?)
                """, Long.class, site.toString(), day.toString());
        return count == null ? 0 : count;
    }

    private String path(final String query) {
        return "/api/v1/sites/" + site + "/traffic-spikes" + query;
    }

    private JsonNode spikes(final String query) throws IOException, InterruptedException {
        final HttpResponse<String> response = send("GET", path(query), owner, null);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return json(response);
    }

    private static String signedUp(final String name) {
        final String subject = "user-" + UUID.randomUUID();
        IDP.userinfo(subject, Map.of("sub", subject, "email", subject + "@example.com", "email_verified", true,
                "name", name));
        return IDP.token(subject);
    }

    private HttpResponse<String> send(final String method, final String path, final String token,
            final @Nullable String body) throws IOException, InterruptedException {
        final HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + token)
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body))
                .build();
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        }
    }

    private static JsonNode json(final HttpResponse<String> response) {
        return JSON.readTree(response.body());
    }

    private static void await(final String what, final BooleanSupplier condition) {
        final long deadline = System.nanoTime() + WAIT.toNanos();
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("Timed out waiting until " + what);
            }
            try {
                Thread.sleep(200);
            } catch (final InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new AssertionError(exception);
            }
        }
    }
}
