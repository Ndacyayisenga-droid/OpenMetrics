package com.openmetrics.diagnostics;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.ClickHouse;
import com.openmetrics.identity.TestIdentityProvider;
import com.openmetrics.usage.UsageMetering;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Date;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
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
 * The data-quality view end to end: events and diagnostics written to ClickHouse and ingest counters to PostgreSQL as
 * ingest writes them, the usage ledger's rows written by the metering job, and everything read back through
 * {@code GET /api/v1/sites/{site_id}/data-quality} and compared with {@code listDiagnostics} and the ledger.
 *
 * <p>Requests commit in the server's threads, so the users of the test provider and everything they created are
 * deleted after each test. Rows stay in ClickHouse under the deleted site's ID, which no other test uses; the ledger
 * rows stay too (they cannot be deleted).
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class DataQualityIntegrationTests extends AbstractIntegrationTest {

    private static final TestIdentityProvider IDP = new TestIdentityProvider();

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")
            .withZone(ZoneOffset.UTC);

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

    @Autowired
    private UsageMetering metering;

    private JdbcTemplate clickHouse;

    private String owner;

    private UUID organization;

    private UUID site;

    /** A moment of today (UTC) that is safely in the past. */
    private Instant now;

    @BeforeEach
    void signUpOwnerWithASite() throws IOException, InterruptedException {
        clickHouse = new JdbcTemplate(clickHouseDataSource);
        now = Instant.now().minusSeconds(1);
        owner = signedUp("Ada Lovelace");
        organization = UUID.fromString(json(send("GET", "/api/v1/organizations", owner)).get("data").get(0)
                .get("id").asString());
        final HttpResponse<String> created = send("POST", "/api/v1/organizations/" + organization + "/sites", owner,
                JSON.writeValueAsString(Map.of("name", "Example", "timezone", "UTC", "hostnames",
                        List.of("example.com"))));
        assertThat(created.statusCode()).as("status code of creating the site").isEqualTo(201);
        site = UUID.fromString(json(created).get("id").asString());
        jdbc.update("""
                INSERT INTO environments (site_id, name, validation_mode) VALUES (?, 'staging', 'off')
                """, site);
    }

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

    private static String signedUp(final String name) {
        final String subject = "user-" + UUID.randomUUID();
        IDP.userinfo(subject, Map.of("sub", subject, "email", subject + "@example.com", "email_verified", true,
                "name", name));
        return IDP.token(subject);
    }

    private HttpResponse<String> send(final String method, final String path, final String token)
            throws IOException, InterruptedException {
        return send(method, path, token, null);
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

    /** Stores copies of one event as ingest does, received at the given time. */
    private void stored(final String environment, final String name, final UUID eventId, final Instant receivedAt,
            final boolean bot, final int copies) {
        for (int i = 0; i < copies; i++) {
            clickHouse.update("""
                    INSERT INTO events (site_id, environment, local_date, timestamp, received_at, event_id, name, is_bot,
                        validation_status, ingest_version)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'valid', 'test')
                    """, site.toString(), environment, receivedAt.atZone(ZoneOffset.UTC).toLocalDate().toString(),
                    TIMESTAMP.format(receivedAt), TIMESTAMP.format(receivedAt), eventId.toString(), name, bot);
        }
    }

    private void stored(final String name, final int copies) {
        stored("production", name, UUID.randomUUID(), now, false, copies);
    }

    /** Records diagnostics as ingest does. */
    private void diagnosed(final String environment, final @Nullable String name, final String outcome,
            final String code, final Instant receivedAt, final int count) {
        for (int i = 0; i < count; i++) {
            clickHouse.update("""
                    INSERT INTO ingest_diagnostics (id, site_id, environment, received_at, outcome, code, event_index,
                        event_id, event_name, pointer, detail, payload)
                    VALUES (generateUUIDv4(), ?, ?, ?, ?, ?, 0, NULL, ?, NULL, NULL, '{}')
                    """, site.toString(), environment, TIMESTAMP.format(receivedAt), outcome, code, name);
        }
    }

    private void diagnosed(final @Nullable String name, final String outcome, final String code, final int count) {
        diagnosed("production", name, outcome, code, now, count);
    }

    /** What ingest counted for the site's production today. */
    private void counted(final long stored, final long retried, final long rejected) {
        jdbc.update("""
                INSERT INTO ingest_daily_counts (site_id, environment, day, organization_id, stored_events, bot_events,
                    retried_events, rejected_events)
                VALUES (?, 'production', ?, ?, ?, 0, ?, ?)
                """, site, Date.valueOf(today()), organization, stored, retried, rejected);
    }

    private LocalDate today() {
        return now.atZone(ZoneOffset.UTC).toLocalDate();
    }

    private JsonNode dataQuality(final String query) throws IOException, InterruptedException {
        final HttpResponse<String> response = send("GET", "/api/v1/sites/" + site + "/data-quality" + query, owner);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return json(response);
    }

    private static JsonNode row(final JsonNode events, final @Nullable String name) {
        return events.valueStream().filter(event -> name == null ? event.get("event_name").isNull()
                : name.equals(event.get("event_name").asString())).findFirst().orElseThrow();
    }

    private static List<Long> counts(final JsonNode row) {
        return List.of(row.get("stored").asLong(), row.get("warned").asLong(), row.get("rejected").asLong(),
                row.get("duplicates").asLong());
    }

    @Test
    void shouldCountStoredWarnedRejectedAndDuplicateEventsPerName() throws IOException, InterruptedException {
        // GIVEN
        stored("signup", 1);
        stored("signup", 3);
        stored("pageview", 1);
        stored("pageview", 2);
        stored("production", "pageview", UUID.randomUUID(), now, true, 4);
        diagnosed("signup", "rejected", "schema_violation", 2);
        diagnosed("signup", "warned", "personal_data_suspected", 1);
        diagnosed(null, "rejected", "invalid_event_name", 1);

        // WHEN
        final JsonNode body = dataQuality("");

        // THEN
        assertThat(body.get("environment").asString()).isEqualTo("production");
        assertThat(body.get("to").asString()).isEqualTo(today().toString());
        assertThat(body.get("from").asString()).isEqualTo(today().minusDays(6).toString());
        final JsonNode events = body.get("events");
        assertThat(events.valueStream().map(event -> event.get("event_name").isNull() ? null
                : event.get("event_name").asString())).containsExactly("signup", "pageview", null);
        assertThat(counts(row(events, "signup"))).as("signup").containsExactly(2L, 0L + 1, 2L, 2L);
        assertThat(counts(row(events, "pageview"))).as("pageview, bots left out").containsExactly(2L, 0L, 0L, 1L);
        assertThat(counts(row(events, null))).as("no string name").containsExactly(0L, 0L, 1L, 0L);
        assertThat(counts(body.get("totals"))).containsExactly(4L, 1L, 3L, 3L);
        assertThat(body.get("codes").valueStream().map(code -> code.get("outcome").asString() + "/"
                + code.get("code").asString() + "=" + code.get("count").asLong())).containsExactly(
                "rejected/schema_violation=2", "rejected/invalid_event_name=1", "warned/personal_data_suspected=1");
    }

    @Test
    void shouldMatchTheDiagnosticsList() throws IOException, InterruptedException {
        // GIVEN
        diagnosed("signup", "rejected", "schema_violation", 3);
        diagnosed("signup", "warned", "value_truncated", 2);
        diagnosed("search", "warned", "value_truncated", 1);

        // WHEN
        final JsonNode events = dataQuality("").get("events");

        // THEN
        for (final String name : List.of("signup", "search")) {
            for (final String outcome : List.of("rejected", "warned")) {
                final JsonNode listed = json(send("GET", "/api/v1/sites/" + site + "/diagnostics?event_name=" + name
                        + "&outcome=" + outcome + "&limit=100", owner)).get("data");
                assertThat(row(events, name).get(outcome).asLong()).as(name + " " + outcome)
                        .isEqualTo(listed.size());
            }
        }
    }

    @Test
    void shouldMatchTheMeteringJob() throws IOException, InterruptedException {
        // GIVEN: what ingest stored and counted today, with 2 retries acknowledged without storing
        stored("signup", 2);
        stored("pageview", 1);
        stored("pageview", 1);
        diagnosed("signup", "rejected", "schema_violation", 2);
        counted(4, 2, 2);

        // WHEN: the job meters the site's open days, and an adjustment corrects one (not the job's count)
        metering.closeOpenDays(site);
        jdbc.update("""
                INSERT INTO usage_daily (organization_id, site_id, environment, day, kind, billable_events,
                    duplicate_events, rejected_events, reason)
                VALUES (?, ?, 'production', ?, 'adjustment', -1, 0, 0, 'Test correction')
                """, organization, site, Date.valueOf(today()));
        final JsonNode body = dataQuality("");

        // THEN
        final JsonNode days = body.get("days");
        assertThat(days).hasSize(1);
        final JsonNode day = days.get(0);
        assertThat(day.get("day").asString()).isEqualTo(today().toString());
        final JsonNode totals = body.get("totals");
        assertThat(day.get("billable").asLong()).as("billable").isEqualTo(totals.get("stored").asLong());
        assertThat(day.get("duplicates").asLong()).as("stored copies and retries")
                .isEqualTo(totals.get("duplicates").asLong() + 2);
        assertThat(day.get("rejected").asLong()).as("rejected").isEqualTo(totals.get("rejected").asLong());
        assertThat(List.of(day.get("billable").asLong(), day.get("duplicates").asLong(), day.get("rejected").asLong()))
                .containsExactly(3L, 3L, 2L);
    }

    @Test
    void shouldCountOnlyTheRangeAndTheEnvironment() throws IOException, InterruptedException {
        // GIVEN: one event and one diagnostic yesterday, one of each today, and one of each in staging
        final Instant yesterday = today().atStartOfDay(ZoneOffset.UTC).toInstant().minusSeconds(3_600);
        stored("production", "signup", UUID.randomUUID(), yesterday, false, 1);
        diagnosed("production", "signup", "rejected", "schema_violation", yesterday, 1);
        stored("signup", 1);
        diagnosed("signup", "rejected", "schema_violation", 1);
        stored("staging", "signup", UUID.randomUUID(), now, false, 1);
        diagnosed("staging", "signup", "warned", "value_truncated", now, 1);

        // WHEN / THEN
        assertThat(counts(dataQuality("?days=1").get("totals"))).as("today").containsExactly(1L, 0L, 1L, 0L);
        assertThat(counts(dataQuality("?days=2").get("totals"))).as("since yesterday")
                .containsExactly(2L, 0L, 2L, 0L);
        assertThat(counts(dataQuality("?environment=staging").get("totals"))).as("staging")
                .containsExactly(1L, 1L, 0L, 0L);
        assertThat(dataQuality("?days=1").get("from").asString()).isEqualTo(today().toString());
    }

    @Test
    void shouldBeEmptyForASiteWithoutEvents() throws IOException, InterruptedException {
        // WHEN
        final JsonNode body = dataQuality("");

        // THEN
        assertThat(body.get("events")).isEmpty();
        assertThat(body.get("codes")).isEmpty();
        assertThat(body.get("days")).isEmpty();
        assertThat(counts(body.get("totals"))).containsExactly(0L, 0L, 0L, 0L);
    }

    @Test
    void shouldRefuseUnknownEnvironmentsAndRangesAndLetOnlyMembersRead() throws IOException, InterruptedException {
        // GIVEN
        final String viewer = signedUp("Grace Hopper");
        final UUID user = UUID.fromString(json(send("GET", "/api/v1/me", viewer)).get("id").asString());
        jdbc.update("INSERT INTO memberships (organization_id, user_id, role) VALUES (?, ?, 'viewer')", organization,
                user);
        final String path = "/api/v1/sites/" + site + "/data-quality";

        // WHEN / THEN
        assertThat(send("GET", path + "?environment=preview", owner).statusCode()).isEqualTo(404);
        assertThat(send("GET", path + "?days=0", owner).statusCode()).isEqualTo(422);
        assertThat(send("GET", path + "?days=15", owner).statusCode()).isEqualTo(422);
        assertThat(send("GET", path + "?days=14", owner).statusCode()).isEqualTo(200);
        assertThat(send("GET", path, viewer).statusCode()).isEqualTo(200);
        assertThat(send("GET", path, signedUp("Mallory")).statusCode()).isEqualTo(404);
    }
}
