package com.openmetrics.imports;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.ClickHouse;
import com.openmetrics.identity.TestIdentityProvider;
import com.openmetrics.jobs.JobQueue;
import com.openmetrics.jobs.JobRequest;
import com.openmetrics.storage.ObjectStorage;
import com.openmetrics.storage.TestObjectStorage;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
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
 * Imports end to end: the API of signed-in users, the upload through the presigned link to the S3 gateway
 * ({@link TestObjectStorage}), the import job of the test context, the staging table and the events in ClickHouse.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
        "openmetrics.jobs.poll-interval=50ms",
        "openmetrics.imports.batch-rows=2"})
class ImportsIntegrationTests extends AbstractIntegrationTest {

    private static final TestIdentityProvider IDP = new TestIdentityProvider();

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final Duration WAIT = Duration.ofSeconds(30);

    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")
            .withZone(ZoneOffset.UTC);

    private static final String HEADER = "timestamp,name,visitor_id,url,referrer,country_code,revenue_amount,"
            + "revenue_currency,properties\n";

    @DynamicPropertySource
    static void services(final DynamicPropertyRegistry registry) {
        registry.add("openmetrics.identity.issuer", () -> TestIdentityProvider.ISSUER);
        registry.add("openmetrics.identity.audience", () -> TestIdentityProvider.AUDIENCE);
        registry.add("openmetrics.identity.jwk-set-uri", () -> IDP.url() + "/jwks");
        registry.add("openmetrics.identity.userinfo-uri", () -> IDP.url() + "/userinfo");
        TestObjectStorage.register(registry);
    }

    private final HttpClient http = HttpClient.newHttpClient();

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    @ClickHouse
    private DataSource clickHouseSource;

    @Autowired
    private ObjectStorage storage;

    private JdbcTemplate clickHouse;

    private String owner;

    private UUID organization;

    private UUID site;

    /** Days in UTC, the site's timezone. */
    private final LocalDate today = LocalDate.now(ZoneOffset.UTC);

    @BeforeEach
    void signUpOwnerWithASite() throws IOException, InterruptedException {
        clickHouse = new JdbcTemplate(clickHouseSource);
        owner = signedUp("user-" + UUID.randomUUID(), "Ada Lovelace");
        organization = UUID.fromString(json(send("GET", "/api/v1/organizations", owner, null))
                .get("data").get(0).get("id").asString());
        final HttpResponse<String> created = send("POST", "/api/v1/organizations/" + organization + "/sites", owner,
                JSON.writeValueAsString(Map.of("name", "Shop", "timezone", "UTC", "hostnames",
                        List.of("shop.example.com"))));
        assertThat(created.statusCode()).as("site created").isEqualTo(201);
        site = UUID.fromString(json(created).get("id").asString());
    }

    @AfterEach
    void deleteUsersAndTheirData() {
        storage.deleteSite(site);
        clickHouse.execute("ALTER TABLE events DELETE WHERE site_id = '" + site + "'");
        final List<UUID> users = jdbc.queryForList("SELECT id FROM users WHERE idp_issuer = ?", UUID.class,
                TestIdentityProvider.ISSUER);
        for (final UUID user : users) {
            jdbc.update("""
                    DELETE FROM jobs WHERE key IN (SELECT 'import:' || i.id FROM import_jobs i
                        JOIN memberships m ON m.organization_id = i.organization_id WHERE m.user_id = ?)
                    """, user);
            jdbc.update("DELETE FROM audit_log WHERE actor_id = ?", user);
            jdbc.update("""
                    DELETE FROM audit_log WHERE organization_id IN (SELECT organization_id FROM memberships
                                                                    WHERE user_id = ?)""", user);
            jdbc.update("""
                    DELETE FROM organizations WHERE id IN (SELECT organization_id FROM memberships WHERE user_id = ?)
                    """, user);
        }
        jdbc.update("DELETE FROM users WHERE idp_issuer = ?", TestIdentityProvider.ISSUER);
    }

    @Test
    void shouldImportACsvFileAsEventsMarkedAsImported() throws Exception {
        // GIVEN a file of three events on two days
        final LocalDate day = today.minusDays(10);
        final String csv = HEADER
                + day + "T09:00:00Z,pageview,v1,https://shop.example.com/pricing?utm_source=news&utm_medium=email,"
                + ",DE,,,\n"
                + day + "T09:05:00Z,purchase,v1,https://shop.example.com/cart,https://shop.example.com/pricing,DE,"
                + "49.90,EUR,\"{\"\"plan\"\":\"\"pro\"\"}\"\n"
                + day.plusDays(1) + "T10:00:00Z,pageview,v2,https://shop.example.com/,https://www.google.com/,"
                + ",,,\n";

        // WHEN it is created, uploaded and started
        final HttpResponse<String> created = create(owner, "csv", "history.csv", csv.length());
        assertThat(created.statusCode()).as("status code of %s", created.body()).isEqualTo(201);
        final JsonNode awaiting = json(created);
        final String id = awaiting.get("id").asString();
        assertThat(created.headers().firstValue("Location")).hasValue("/api/v1/imports/" + id);
        assertThat(awaiting.get("status").asString()).isEqualTo("awaiting_upload");
        assertThat(awaiting.get("environment").asString()).isEqualTo("production");
        assertThat(upload(awaiting, csv)).isEqualTo(200);
        final HttpResponse<String> started = send("POST", "/api/v1/imports/" + id + "/start", owner, null);
        assertThat(started.statusCode()).as("status code of %s", started.body()).isEqualTo(202);
        assertThat(json(started).get("status").asString()).isIn("queued", "running", "succeeded");
        assertThat(json(started).get("upload_url").isNull()).isTrue();

        // THEN
        final JsonNode done = awaitStatus(id, "succeeded");
        assertThat(done.get("rows").asLong()).isEqualTo(3);
        assertThat(done.get("imported_rows").asLong()).isEqualTo(3);
        assertThat(done.get("first_date").asString()).isEqualTo(day.toString());
        assertThat(done.get("last_date").asString()).isEqualTo(day.plusDays(1).toString());
        assertThat(done.get("row_error_count").asLong()).isZero();
        // AND the events are in ClickHouse, mapped and marked with the import
        final List<String> events = clickHouse.query("""
                SELECT concat(name, '|', toString(local_date), '|', pathname, '|', channel, '|', country_code, '|',
                    ifNull(toString(toFloat64(revenue_amount)), ''), '|', props_string['plan'], '|', ingest_version, '|',
                    toString(received_at = timestamp))
                FROM events WHERE import_id = toUUID(?) ORDER BY timestamp""", (row, number) -> row.getString(1), id);
        assertThat(events).containsExactly(
                "pageview|" + day + "|/pricing|email|DE|||import-csv|1",
                "purchase|" + day + "|/cart|direct|DE|49.9|pro|import-csv|1",
                "pageview|" + day.plusDays(1) + "|/|organic_search||||import-csv|1");
        // AND nothing is left behind, and the rollups of both days are built again
        assertThat(clickHouse.queryForObject("SELECT count() FROM import_staging WHERE import_id = toUUID(?)",
                Long.class, id)).isZero();
        assertThat(storage.size(ObjectStorage.sitePrefix(site) + "imports/" + id)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT payload::text FROM jobs WHERE key = ?", String.class,
                "rollup-rebuild:import:" + id)).contains(day.toString(), day.plusDays(1).toString());
        assertThat(jdbc.queryForList("SELECT action FROM audit_log WHERE target_id = ? ORDER BY id", String.class,
                site)).contains("import.created", "import.started", "import.succeeded");
    }

    @Test
    void shouldImportAGa4Export() throws Exception {
        // GIVEN two page views and a session_start, which GA4 records for itself
        final long micros = today.minusDays(5).atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli() * 1000;
        final String pageView = Ga4RowsTests.PAGE_VIEW.replace("1772366400123456", Long.toString(micros));
        final String file = pageView + "\n" + pageView.replace("page_view", "session_start") + "\n"
                + pageView.replace("1234567890.1772366000", "other-visitor") + "\n";

        // WHEN
        final String id = createUploadAndStart("ga4", file);

        // THEN
        final JsonNode done = awaitStatus(id, "succeeded");
        assertThat(done.get("rows").asLong()).isEqualTo(3);
        assertThat(done.get("imported_rows").asLong()).isEqualTo(2);
        assertThat(clickHouse.queryForObject("""
                SELECT concat(toString(count()), '|', toString(uniqExact(visitor_id)), '|', any(name), '|',
                    any(country_code), '|', any(device_type), '|', any(utm_source), '|', any(ingest_version))
                FROM events WHERE import_id = toUUID(?)""", String.class, id))
                .isEqualTo("2|2|pageview|DE|mobile|newsletter|import-ga4");
    }

    @Test
    void shouldLeaveNoDataBehindWhenARowIsInvalid() throws Exception {
        // GIVEN two good rows (more than a batch of the test's 2 rows is staged first) and two bad ones
        final LocalDate day = today.minusDays(3);
        final String csv = HEADER
                + day + "T09:00:00Z,signup,v1,,,,,,\n"
                + day + "T09:01:00Z,signup,v2,,,,,,\n"
                + day + "T09:02:00Z,signup,v3,,,,,,\n"
                + day + "T09:03:00Z,sign up,v4,,,,,,\n"
                + today.plusDays(2) + "T09:00:00Z,signup,v5,,,,,,\n";

        // WHEN
        final String id = createUploadAndStart("csv", csv);

        // THEN
        final JsonNode failed = awaitStatus(id, "failed");
        assertThat(failed.get("error").asString()).isEqualTo("invalid_rows");
        assertThat(failed.get("error_detail").asString()).isEqualTo("2 rows are invalid. Nothing was imported.");
        assertThat(failed.get("rows").asLong()).isEqualTo(5);
        assertThat(failed.get("row_error_count").asLong()).isEqualTo(2);
        assertThat(failed.get("row_errors").get(0).get("row").asLong()).isEqualTo(4);
        assertThat(failed.get("row_errors").get(0).get("field").asString()).isEqualTo("name");
        assertThat(failed.get("row_errors").get(1).get("row").asLong()).isEqualTo(5);
        assertThat(failed.get("row_errors").get(1).get("field").asString()).isEqualTo("timestamp");
        assertThat(failed.get("row_errors").get(1).get("message").asString()).startsWith("After today");
        assertThat(failed.get("imported_rows").isNull()).isTrue();
        assertThat(clickHouse.queryForObject("SELECT count() FROM events WHERE site_id = toUUID(?)", Long.class,
                site.toString())).isZero();
        assertThat(clickHouse.queryForObject("SELECT count() FROM import_staging WHERE import_id = toUUID(?)",
                Long.class, id)).isZero();
        assertThat(storage.size(ObjectStorage.sitePrefix(site) + "imports/" + id)).isEmpty();
        assertThat(jdbc.queryForList("""
                SELECT action || ' ' || (details ->> 'error') FROM audit_log
                WHERE target_id = ? AND details ->> 'import_id' = ? AND actor_type = 'system'""", String.class, site, id))
                .containsExactly("import.failed invalid_rows");
    }

    @Test
    void shouldRefuseDaysThatWouldBeCountedTwiceOrAreOutsideTheRetention() throws Exception {
        // GIVEN the site tracked data from 5 days ago, and an earlier import added 20 to 18 days ago
        tracked(today.minusDays(5));
        jdbc.update("""
                INSERT INTO import_jobs (organization_id, site_id, source, environment, file_name, size_bytes, status,
                                         first_date, last_date, upload_expires_at, finished_at)
                VALUES (?, ?, 'csv', 'production', 'old.csv', 1, 'succeeded', ?, ?, now(), now())""",
                organization, site, today.minusDays(20), today.minusDays(18));
        final String csv = HEADER
                + today.minusDays(6) + "T12:00:00Z,signup,v1,,,,,,\n"
                + today.minusDays(5) + "T00:00:00Z,signup,v1,,,,,,\n"
                + today.minusDays(19) + "T12:00:00Z,signup,v1,,,,,,\n"
                + today.minusMonths(25) + "T12:00:00Z,signup,v1,,,,,,\n";

        // WHEN
        final String id = createUploadAndStart("csv", csv);

        // THEN
        final JsonNode failed = awaitStatus(id, "failed");
        final List<String> problems = new ArrayList<>();
        failed.get("row_errors").forEach(error -> problems.add(error.get("row").asLong() + ": "
                + error.get("message").asString()));
        assertThat(problems).hasSize(3);
        assertThat(problems.get(0)).startsWith("2: On or after " + today.minusDays(5) + ", the first day");
        assertThat(problems.get(1)).startsWith("3: Within " + today.minusDays(20) + " to " + today.minusDays(18));
        assertThat(problems.get(2)).startsWith("4: Before " + today.minusMonths(24));
    }

    @Test
    void shouldFailAFileThatIsNotOfItsFormat() throws Exception {
        // WHEN
        final String id = createUploadAndStart("csv", "timestamp,name,visitor_id,pathname\n");

        // THEN
        final JsonNode failed = awaitStatus(id, "failed");
        assertThat(failed.get("error").asString()).isEqualTo("unreadable");
        assertThat(failed.get("error_detail").asString()).startsWith("Unknown column \"pathname\".");
    }

    @Test
    void shouldDeleteImportedEventsWithDeletionRequestsAndRetention(@Autowired final JobQueue jobs)
            throws Exception {
        // GIVEN imported events 40 and 3 days ago
        final String csv = HEADER
                + today.minusDays(40) + "T12:00:00Z,signup,v1,,,,,,\n"
                + today.minusDays(3) + "T12:00:00Z,signup,v1,,,,,,\n"
                + today.minusDays(3) + "T12:00:00Z,newsletter,v1,,,,,,\n";
        final String id = createUploadAndStart("csv", csv);
        awaitStatus(id, "succeeded");

        // WHEN the newsletter events are deleted
        final HttpResponse<String> deletion = send("POST", "/api/v1/sites/" + site + "/deletion-requests", owner,
                JSON.writeValueAsString(Map.of("event_name", "newsletter")));
        assertThat(deletion.statusCode()).as("status code of %s", deletion.body()).isEqualTo(202);

        // THEN they are gone
        awaitEvents(id, 2);

        // WHEN the site keeps one month, and retention is enforced
        final HttpResponse<String> retention = send("PATCH", "/api/v1/sites/" + site, owner,
                JSON.writeValueAsString(Map.of("retention_months", 1)));
        assertThat(retention.statusCode()).as("status code of %s", retention.body()).isEqualTo(200);
        jobs.enqueue(JobRequest.of("retention-enforcement", Map.of()).withKey("retention-test:" + id));

        // THEN the event 40 days ago is gone
        awaitEvents(id, 1);
        assertThat(clickHouse.queryForObject("SELECT toString(local_date) FROM events WHERE import_id = toUUID(?)",
                String.class, id)).isEqualTo(today.minusDays(3).toString());
    }

    @Test
    void shouldCheckTheUploadTheStateAndTheRoles() throws Exception {
        // GIVEN
        final String viewer = member("viewer");
        final String admin = member("admin");
        final String stranger = signedUp("user-" + UUID.randomUUID(), "Mallory");
        final String csv = HEADER + today.minusDays(3) + "T12:00:00Z,signup,v1,,,,,,\n";

        // THEN the request is checked
        assertFieldError(send("POST", "/api/v1/sites/" + site + "/imports", owner, JSON.writeValueAsString(Map.of(
                "source", "csv", "file_name", "a.csv", "size_bytes", 10, "environment", "qa"))), "/environment");
        assertFieldError(create(owner, "csv", "a.csv", 536_870_913), "/size_bytes");
        assertFieldError(create(owner, "xls", "a.csv", 10), "/source");
        assertProblem(create(viewer, "csv", "a.csv", 10), 403, "forbidden");
        assertProblem(create(stranger, "csv", "a.csv", 10), 404, "not_found");
        assertProblem(send("GET", "/api/v1/sites/" + site + "/imports", viewer, null), 403, "forbidden");

        // AND an import needs its file, of the announced size, and is one at a time
        final JsonNode awaiting = json(create(admin, "csv", "a.csv", csv.length()));
        final String id = awaiting.get("id").asString();
        assertProblem(send("POST", "/api/v1/imports/" + id + "/start", owner, null), 409, "conflict");
        assertProblem(create(owner, "csv", "b.csv", 10), 409, "conflict");
        assertThat(upload(awaiting, csv + "extra")).as("an upload of another size").isEqualTo(403);
        assertProblem(send("POST", "/api/v1/imports/" + id + "/start", owner, null), 409, "conflict");
        assertProblem(send("GET", "/api/v1/imports/" + id, viewer, null), 403, "forbidden");
        assertProblem(send("GET", "/api/v1/imports/" + id, stranger, null), 404, "not_found");
        assertProblem(send("DELETE", "/api/v1/imports/" + id, stranger, null), 404, "not_found");
        assertProblem(send("POST", "/api/v1/imports/" + id + "/start", stranger, null), 404, "not_found");

        // AND a cancelled import is gone for good
        assertThat(upload(awaiting, csv)).isEqualTo(200);
        assertThat(send("DELETE", "/api/v1/imports/" + id, admin, null).statusCode()).isEqualTo(204);
        final JsonNode cancelled = json(send("GET", "/api/v1/imports/" + id, owner, null));
        assertThat(cancelled.get("status").asString()).isEqualTo("cancelled");
        assertThat(cancelled.get("upload_url").isNull()).isTrue();
        assertThat(storage.size(ObjectStorage.sitePrefix(site) + "imports/" + id)).isEmpty();
        assertProblem(send("POST", "/api/v1/imports/" + id + "/start", owner, null), 409, "conflict");
        assertThat(send("DELETE", "/api/v1/imports/" + id, owner, null).statusCode()).isEqualTo(204);
        assertThat(jdbc.queryForList("SELECT action FROM audit_log WHERE target_id = ? ORDER BY id", String.class,
                site)).contains("import.created", "import.cancelled");

        // AND the next import may start, and starting it twice changes nothing
        final String next = createUploadAndStart("csv", csv);
        awaitStatus(next, "succeeded");
        assertThat(send("POST", "/api/v1/imports/" + next + "/start", owner, null).statusCode()).isEqualTo(202);
        assertThat(json(send("GET", "/api/v1/sites/" + site + "/imports", owner, null)).get("data")).hasSize(2);
        assertThat(clickHouse.queryForObject("SELECT count() FROM events WHERE import_id = toUUID(?)", Long.class,
                next)).isEqualTo(1);
    }

    private String createUploadAndStart(final String source, final String file)
            throws IOException, InterruptedException {
        final HttpResponse<String> created = create(owner, source, "file", file.getBytes(StandardCharsets.UTF_8)
                .length);
        assertThat(created.statusCode()).as("status code of %s", created.body()).isEqualTo(201);
        assertThat(upload(json(created), file)).isEqualTo(200);
        final String id = json(created).get("id").asString();
        final HttpResponse<String> started = send("POST", "/api/v1/imports/" + id + "/start", owner, null);
        assertThat(started.statusCode()).as("status code of %s", started.body()).isEqualTo(202);
        return id;
    }

    private int upload(final JsonNode created, final String file) throws IOException, InterruptedException {
        return http.send(HttpRequest.newBuilder(URI.create(created.get("upload_url").asString()))
                .PUT(HttpRequest.BodyPublishers.ofByteArray(file.getBytes(StandardCharsets.UTF_8))).build(),
                HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    private void tracked(final LocalDate day) {
        final Instant time = day.atTime(12, 0).toInstant(ZoneOffset.UTC);
        clickHouse.update("""
                INSERT INTO events (site_id, environment, local_date, timestamp, received_at, event_id, name, visitor_id,
                    validation_status, ingest_version)
                SELECT toUUID(?), 'production', toDate(?), toDateTime64(?, 3, 'UTC'), toDateTime64(?, 3, 'UTC'),
                    generateUUIDv4(), 'pageview', rand64(), 'valid', 'test'""", site.toString(), day.toString(),
                TIMESTAMP.format(time), TIMESTAMP.format(time));
    }

    private JsonNode awaitStatus(final String id, final String status) throws IOException, InterruptedException {
        final Instant deadline = Instant.now().plus(WAIT);
        JsonNode current = json(send("GET", "/api/v1/imports/" + id, owner, null));
        while (!status.equals(current.get("status").asString()) && Instant.now().isBefore(deadline)) {
            Thread.sleep(100);
            current = json(send("GET", "/api/v1/imports/" + id, owner, null));
        }
        assertThat(current.get("status").asString()).as("status of %s", current).isEqualTo(status);
        return current;
    }

    private void awaitEvents(final String id, final long count) throws InterruptedException {
        final Instant deadline = Instant.now().plus(WAIT);
        long current = imported(id);
        while (current != count && Instant.now().isBefore(deadline)) {
            Thread.sleep(200);
            current = imported(id);
        }
        assertThat(current).as("imported events").isEqualTo(count);
    }

    private long imported(final String id) {
        return clickHouse.queryForObject("SELECT count() FROM events WHERE import_id = toUUID(?)", Long.class, id);
    }

    private HttpResponse<String> create(final String token, final String source, final String fileName,
            final long size) throws IOException, InterruptedException {
        return send("POST", "/api/v1/sites/" + site + "/imports", token, JSON.writeValueAsString(Map.of(
                "source", source, "file_name", fileName, "size_bytes", size)));
    }

    private static String signedUp(final String subject, final String name) {
        IDP.userinfo(subject, Map.of("sub", subject, "email", subject + "@example.com", "email_verified", true,
                "name", name));
        return IDP.token(subject);
    }

    private String member(final String role) throws IOException, InterruptedException {
        final String token = signedUp("user-" + UUID.randomUUID(), "Grace Hopper");
        final UUID user = UUID.fromString(json(send("GET", "/api/v1/me", token, null)).get("id").asString());
        jdbc.update("INSERT INTO memberships (organization_id, user_id, role) VALUES (?, ?, ?)", organization, user,
                role);
        return token;
    }

    private HttpResponse<String> send(final String method, final String path, final String token,
            final @Nullable String body) throws IOException, InterruptedException {
        final HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body))
                .build();
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private static JsonNode json(final HttpResponse<String> response) {
        return JSON.readTree(response.body());
    }

    private static void assertProblem(final HttpResponse<String> response, final int status, final String code) {
        assertThat(response.statusCode()).as("status code of %s", response.body()).isEqualTo(status);
        assertThat(json(response).get("code").asString()).as("reason code").isEqualTo(code);
    }

    private static void assertFieldError(final HttpResponse<String> response, final String pointer) {
        assertProblem(response, 422, "validation_failed");
        final List<String> pointers = new ArrayList<>();
        json(response).get("errors").forEach(error -> pointers.add(error.get("pointer").asString()));
        assertThat(pointers).as("errors of %s", response.body()).contains(pointer);
    }
}
