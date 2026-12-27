package com.openmetrics.exports;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.ClickHouse;
import com.openmetrics.identity.TestIdentityProvider;
import com.openmetrics.storage.ObjectStorage;
import com.openmetrics.storage.TestObjectStorage;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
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
import java.util.stream.Collectors;
import javax.sql.DataSource;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Exports end to end: the API of signed-in users, the export job of the test context, ClickHouse writing to the S3 gateway
 * ({@link TestObjectStorage}), the download link and the email in Mailpit. The files are read back with ClickHouse's
 * {@code s3} function and compared row by row with the source table.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
        "openmetrics.jobs.poll-interval=50ms",
        "openmetrics.exports.max-rows=40",
        "openmetrics.mail.from=Open Metrics <no-reply@openmetrics.test>"})
class ExportsIntegrationTests extends AbstractIntegrationTest {

    private static final TestIdentityProvider IDP = new TestIdentityProvider();

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final Duration WAIT = Duration.ofSeconds(30);

    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")
            .withZone(ZoneOffset.UTC);

    private static final GenericContainer<?> MAILPIT = new GenericContainer<>("axllent/mailpit:v1.35.1")
            .withExposedPorts(1025, 8025)
            .waitingFor(Wait.forHttp("/readyz").forPort(8025));

    static {
        MAILPIT.start();
    }

    @DynamicPropertySource
    static void services(final DynamicPropertyRegistry registry) {
        registry.add("openmetrics.identity.issuer", () -> TestIdentityProvider.ISSUER);
        registry.add("openmetrics.identity.audience", () -> TestIdentityProvider.AUDIENCE);
        registry.add("openmetrics.identity.jwk-set-uri", () -> IDP.url() + "/jwks");
        registry.add("openmetrics.identity.userinfo-uri", () -> IDP.url() + "/userinfo");
        registry.add("spring.mail.host", MAILPIT::getHost);
        registry.add("spring.mail.port", () -> MAILPIT.getMappedPort(1025));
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

    private String ownerEmail;

    private UUID organization;

    private UUID site;

    private final LocalDate first = LocalDate.now(ZoneOffset.UTC).minusDays(3);

    private final LocalDate second = first.plusDays(1);

    @BeforeEach
    void signUpOwnerWithASite() throws IOException, InterruptedException {
        clickHouse = new JdbcTemplate(clickHouseSource);
        final String subject = "user-" + UUID.randomUUID();
        ownerEmail = subject + "@example.com";
        owner = signedUp(subject, "Ada Lovelace");
        organization = UUID.fromString(json(send("GET", "/api/v1/organizations", owner, null))
                .get("data").get(0).get("id").asString());
        final HttpResponse<String> created = send("POST", "/api/v1/organizations/" + organization + "/sites", owner,
                JSON.writeValueAsString(Map.of("name", "Shop", "timezone", "UTC", "hostnames",
                        List.of("shop-" + UUID.randomUUID() + ".example.com"))));
        assertThat(created.statusCode()).as("site created").isEqualTo(201);
        site = UUID.fromString(json(created).get("id").asString());
        send("POST", "/api/v1/sites/" + site + "/environments", owner, JSON.writeValueAsString(
                Map.of("name", "staging")));
    }

    @AfterEach
    void deleteUsersAndTheirData() {
        storage.deleteSite(site);
        final List<UUID> users = jdbc.queryForList("SELECT id FROM users WHERE idp_issuer = ?", UUID.class,
                TestIdentityProvider.ISSUER);
        for (final UUID user : users) {
            jdbc.update("""
                    DELETE FROM jobs WHERE key IN (SELECT 'export:' || x.id FROM export_jobs x
                        JOIN memberships m ON m.organization_id = x.organization_id WHERE m.user_id = ?)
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

    @ParameterizedTest
    @ValueSource(strings = {"csv", "parquet"})
    void shouldExportEveryEventOfTheRangeExactly(final String format) throws Exception {
        // GIVEN events with every kind of property, revenue and a bot, and events the export leaves out
        final Instant now = Instant.now();
        event(site, "production", first, "pageview", now, "props_string", "map('plan', 'pro, \"annual\"', 'x', '')");
        event(site, "production", first, "signup", now, "props_number", "map('price', 49.9, 'seats', 3)");
        event(site, "production", second, "purchase", now, "props_bool, revenue_amount, revenue_currency",
                "map('gift', true), toDecimal64(19.99, 4), 'EUR'");
        event(site, "production", second, "click", now, "props_array, props_null", "map('tags', ['a', 'b']), ['note']");
        event(site, "production", second, "pageview", now, "is_bot", "true");
        event(site, "production", second, "pageview", now, "pathname, country_code, city",
                "'/über\nlines', 'DE', 'Köln'");
        event(site, "staging", first, "pageview", now, null, null);
        event(site, "production", first.minusDays(1), "pageview", now, null, null);
        event(UUID.randomUUID(), "production", first, "pageview", now, null, null);

        // WHEN
        final HttpResponse<String> response = create(owner, Map.of("dataset", "events", "format", format,
                "environment", "production", "from", first.toString(), "to", second.toString()));

        // THEN
        assertThat(response.statusCode()).as("status code of %s", response.body()).isEqualTo(202);
        final JsonNode queued = json(response);
        final String id = queued.get("id").asString();
        assertThat(response.headers().firstValue("Location")).hasValue("/api/v1/exports/" + id);
        assertThat(queued.get("status").asString()).isIn("queued", "running");
        assertThat(queued.get("download_url").isNull()).isTrue();
        final JsonNode done = awaitStatus(id, "succeeded");
        assertThat(done.get("rows").asLong()).isEqualTo(6);
        assertThat(done.get("expires_at").asString()).isNotNull();
        final String key = ObjectStorage.sitePrefix(site) + "exports/" + id + "." + format;
        assertThat(storage.size(key)).hasValue(done.get("size_bytes").asLong());
        // AND every row matches ClickHouse, in both directions
        final String source = "SELECT " + ExportQueries.EVENT_COLUMNS + " FROM events WHERE site_id = toUUID('" + site
                + "') AND environment = 'production' AND local_date BETWEEN toDate('" + first + "') AND toDate('"
                + second + "')";
        assertSameRows(source, key, format);
        // AND the link downloads the file
        final HttpResponse<byte[]> download = http.send(HttpRequest.newBuilder(
                URI.create(done.get("download_url").asString())).GET().build(), HttpResponse.BodyHandlers.ofByteArray());
        assertThat(download.statusCode()).isEqualTo(200);
        assertThat(download.body()).hasSize((int) done.get("size_bytes").asLong());
        assertThat(download.headers().firstValue("Content-Disposition")).hasValue("attachment; filename=\""
                + "openmetrics-events-" + first + "-to-" + second + "-production." + format + "\"");
        // AND the owner got an email with a link
        final JsonNode email = awaitEmail(ownerEmail);
        assertThat(email.get("Subject").asString()).isEqualTo("Your export of Shop is ready");
        assertThat(email.get("Text").asString()).contains("6 rows as " + format.toUpperCase())
                .contains(TestObjectStorage.endpoint() + "/" + TestObjectStorage.BUCKET + "/" + key + "?");
        // AND it is listed, and the request is audited
        final JsonNode page = json(send("GET", "/api/v1/sites/" + site + "/exports", owner, null));
        assertThat(page.get("data").get(0).get("id").asString()).isEqualTo(id);
        assertThat(jdbc.queryForList("SELECT action FROM audit_log WHERE target_id = ? ORDER BY id", String.class,
                site)).contains("export.requested");
        // AND its outcome and the link are audited once each, however often the export was read
        send("GET", "/api/v1/exports/" + id, owner, null);
        assertThat(jdbc.queryForList("SELECT action FROM audit_log WHERE target_id = ? ORDER BY id", String.class,
                UUID.fromString(id))).containsExactly("export.succeeded", "export.link_issued");
    }

    @Test
    void shouldExportSessionsOfAllEnvironments() throws Exception {
        // GIVEN
        session("production", first, 3);
        session("staging", second, 1);
        session("production", first.minusDays(5), 2);

        // WHEN
        final String id = json(create(owner, Map.of("dataset", "sessions", "format", "csv", "from", first.toString(),
                "to", second.toString()))).get("id").asString();

        // THEN
        final JsonNode done = awaitStatus(id, "succeeded");
        assertThat(done.get("rows").asLong()).isEqualTo(2);
        assertThat(done.get("environment").isNull()).isTrue();
        assertSameRows("SELECT " + ExportQueries.SESSION_COLUMNS + " FROM sessions WHERE site_id = toUUID('" + site
                + "') AND local_date BETWEEN toDate('" + first + "') AND toDate('" + second + "')",
                ObjectStorage.sitePrefix(site) + "exports/" + id + ".csv", "csv");
    }

    @Test
    void shouldFailAnExportWithTooManyRows() throws Exception {
        // GIVEN more rows than the limit of this test (40)
        clickHouse.update("INSERT INTO events (site_id, environment, local_date, timestamp, received_at, event_id, name,"
                + " is_bot, validation_status, ingest_version) SELECT toUUID(?), 'production', toDate(?), now64(3),"
                + " now64(3), generateUUIDv4(number), 'pageview', false, 'valid', 'test' FROM numbers(41)",
                site.toString(), first.toString());

        // WHEN
        final String id = json(create(owner, Map.of("dataset", "events", "format", "csv", "from", first.toString(),
                "to", first.toString()))).get("id").asString();

        // THEN
        final JsonNode failed = awaitStatus(id, "failed");
        assertThat(failed.get("error").asString()).isEqualTo("too_large");
        assertThat(storage.list(ObjectStorage.sitePrefix(site))).isEmpty();
        assertThat(jdbc.queryForList("SELECT action || ' ' || (details ->> 'error') FROM audit_log WHERE target_id = ?",
                String.class, UUID.fromString(id))).containsExactly("export.failed too_large");
    }

    @Test
    void shouldRefuseAnExpiredOrAlteredLink() throws Exception {
        // GIVEN a file and two links to it
        final String id = json(create(owner, Map.of("dataset", "events", "format", "csv", "from", first.toString(),
                "to", first.toString()))).get("id").asString();
        awaitStatus(id, "succeeded");
        final String key = ObjectStorage.sitePrefix(site) + "exports/" + id + ".csv";
        final URI shortLived = storage.downloadLink(key, Duration.ofSeconds(1), "a.csv");
        final URI valid = storage.downloadLink(key, Duration.ofHours(1), "a.csv");

        // WHEN the first has expired
        Thread.sleep(2_500);

        // THEN
        assertThat(status(valid)).as("valid link").isEqualTo(200);
        assertThat(status(shortLived)).as("expired link").isEqualTo(403);
        assertThat(status(URI.create(valid.toString().replace("a.csv", "b.csv")))).as("altered link").isEqualTo(403);
        assertThat(status(URI.create(TestObjectStorage.endpoint() + "/" + TestObjectStorage.BUCKET + "/" + key)))
                .as("unsigned").isEqualTo(403);
    }

    @Test
    void shouldCancelAnOpenExportAndDeleteAReadyFile() throws Exception {
        // GIVEN a ready export, and a queued one the worker has not picked up
        final String ready = json(create(owner, Map.of("dataset", "events", "format", "parquet",
                "from", first.toString(), "to", first.toString()))).get("id").asString();
        awaitStatus(ready, "succeeded");
        final UUID queued = jdbc.queryForObject("""
                INSERT INTO export_jobs (organization_id, site_id, dataset, format, from_date, to_date)
                VALUES (?, ?, 'events', 'csv', ?, ?) RETURNING id""", UUID.class, organization, site, first, first);

        // WHEN
        final int cancelled = send("DELETE", "/api/v1/exports/" + queued, owner, null).statusCode();
        final int deleted = send("DELETE", "/api/v1/exports/" + ready, owner, null).statusCode();

        // THEN
        assertThat(List.of(cancelled, deleted)).containsExactly(204, 204);
        assertThat(json(send("GET", "/api/v1/exports/" + queued, owner, null)).get("status").asString())
                .isEqualTo("cancelled");
        final JsonNode expired = json(send("GET", "/api/v1/exports/" + ready, owner, null));
        assertThat(expired.get("status").asString()).isEqualTo("expired");
        assertThat(expired.get("download_url").isNull()).isTrue();
        assertThat(storage.list(ObjectStorage.sitePrefix(site))).isEmpty();
        // AND repeating changes nothing
        assertThat(send("DELETE", "/api/v1/exports/" + ready, owner, null).statusCode()).isEqualTo(204);
    }

    @Test
    void shouldDeleteFilesWhoseRetentionEnded(@Autowired final ExportCleanup cleanup) throws Exception {
        // GIVEN a ready export whose retention ended
        final String id = json(create(owner, Map.of("dataset", "events", "format", "csv", "from", first.toString(),
                "to", first.toString()))).get("id").asString();
        awaitStatus(id, "succeeded");
        jdbc.update("UPDATE export_jobs SET expires_at = now() - interval '1 minute' WHERE id = ?::uuid", id);

        // WHEN
        final int deleted = cleanup.deleteExpired();

        // THEN
        assertThat(deleted).isGreaterThanOrEqualTo(1);
        assertThat(json(send("GET", "/api/v1/exports/" + id, owner, null)).get("status").asString())
                .isEqualTo("expired");
        assertThat(storage.list(ObjectStorage.sitePrefix(site))).isEmpty();
    }

    @Test
    void shouldLimitOpenExportsPerOrganization() throws Exception {
        // GIVEN two running exports
        for (int i = 0; i < 2; i++) {
            jdbc.update("""
                    INSERT INTO export_jobs (organization_id, site_id, dataset, format, from_date, to_date, status)
                    VALUES (?, ?, 'events', 'csv', ?, ?, 'running')""", organization, site, first, first);
        }

        // THEN
        assertProblem(create(owner, Map.of("dataset", "events", "format", "csv", "from", first.toString(),
                "to", first.toString())), 409, "conflict");
    }

    @Test
    void shouldCheckTheRequestAndTheRoles() throws Exception {
        // GIVEN
        final String today = LocalDate.now(ZoneOffset.UTC).toString();
        final String viewer = member("viewer");
        final String admin = member("admin");
        final String stranger = signedUp("user-" + UUID.randomUUID(), "Mallory");
        final Map<String, String> valid = Map.of("dataset", "events", "format", "csv", "from", today, "to", today);

        // THEN
        assertFieldError(create(owner, Map.of("dataset", "events", "format", "csv", "from", today,
                "to", first.toString())), "/to");
        assertFieldError(create(owner, Map.of("dataset", "events", "format", "csv", "from", today,
                "to", LocalDate.now(ZoneOffset.UTC).plusDays(2).toString())), "/to");
        assertFieldError(create(owner, Map.of("dataset", "events", "format", "csv", "from", today, "to", today,
                "environment", "qa")), "/environment");
        assertFieldError(create(owner, Map.of("dataset", "logs", "format", "csv", "from", today, "to", today)),
                "/dataset");
        assertProblem(create(viewer, valid), 403, "forbidden");
        assertProblem(create(stranger, valid), 404, "not_found");
        assertProblem(send("GET", "/api/v1/sites/" + site + "/exports", viewer, null), 403, "forbidden");
        final String id = json(create(admin, valid)).get("id").asString();
        assertProblem(send("GET", "/api/v1/exports/" + id, viewer, null), 403, "forbidden");
        assertProblem(send("GET", "/api/v1/exports/" + id, stranger, null), 404, "not_found");
        assertProblem(send("DELETE", "/api/v1/exports/" + id, stranger, null), 404, "not_found");
        assertProblem(send("GET", "/api/v1/exports/" + UUID.randomUUID(), owner, null), 404, "not_found");
        awaitStatus(id, "succeeded");
    }

    /** The file and the source query hold the same rows: none is missing on either side. */
    @Test
    void shouldExportTheLastPeriodOfADueSchedule(@Autowired final ExportScheduling scheduling) throws Exception {
        // GIVEN a daily schedule of all environments, and events of yesterday and today
        final LocalDate today = LocalDate.now(ZoneOffset.UTC);
        final Instant now = Instant.now();
        event(site, "production", today.minusDays(1), "pageview", now, null, null);
        event(site, "staging", today.minusDays(1), "signup", now, null, null);
        event(site, "production", today.minusDays(2), "pageview", now, null, null);
        event(site, "production", today, "pageview", now, null, null);
        final HttpResponse<String> created = send("POST", "/api/v1/sites/" + site + "/export-schedules", owner,
                JSON.writeValueAsString(Map.of("dataset", "events", "format", "csv", "frequency", "daily")));
        assertThat(created.statusCode()).as("status code of %s", created.body()).isEqualTo(201);
        final JsonNode schedule = json(created);
        final String scheduleId = schedule.get("id").asString();
        assertThat(schedule.get("next_run_at").asString()).isEqualTo(today.plusDays(1) + "T06:00:00Z");
        assertThat(schedule.get("environment").isNull()).isTrue();
        assertThat(schedule.get("last_export_id").isNull()).isTrue();
        assertThat(scheduling.runDue()).as("a schedule that is not due").isZero();

        // WHEN it is due
        jdbc.update("UPDATE export_schedules SET next_run_at = now() - interval '1 minute' WHERE id = ?::uuid",
                scheduleId);
        final int runs = scheduling.runDue();

        // THEN it exports yesterday, and runs again tomorrow
        assertThat(runs).isEqualTo(1);
        final JsonNode listed = json(send("GET", "/api/v1/sites/" + site + "/export-schedules", owner, null))
                .get("data").get(0);
        assertThat(listed.get("next_run_at").asString()).isEqualTo(today.plusDays(1) + "T06:00:00Z");
        final String id = listed.get("last_export_id").asString();
        final JsonNode done = awaitStatus(id, "succeeded");
        assertThat(done.get("schedule_id").asString()).isEqualTo(scheduleId);
        assertThat(done.get("from").asString()).isEqualTo(today.minusDays(1).toString());
        assertThat(done.get("to").asString()).isEqualTo(today.minusDays(1).toString());
        assertThat(done.get("rows").asLong()).isEqualTo(2);
        assertThat(awaitEmail(ownerEmail).get("Subject").asString()).isEqualTo("Your export of Shop is ready");
        assertThat(scheduling.runDue()).as("a second run").isZero();
        assertThat(jdbc.queryForList("SELECT action FROM audit_log WHERE target_id = ? ORDER BY id", String.class,
                site)).contains("export_schedule.created", "export.requested");
    }

    @Test
    void shouldWaitWhileTheOrganizationHasTheMostOpenExports(@Autowired final ExportScheduling scheduling)
            throws Exception {
        // GIVEN a due schedule, and two running exports
        final String scheduleId = json(send("POST", "/api/v1/sites/" + site + "/export-schedules", owner,
                JSON.writeValueAsString(Map.of("dataset", "sessions", "format", "parquet", "frequency", "weekly"))))
                .get("id").asString();
        jdbc.update("UPDATE export_schedules SET next_run_at = now() - interval '1 minute' WHERE id = ?::uuid",
                scheduleId);
        for (int i = 0; i < 2; i++) {
            jdbc.update("""
                    INSERT INTO export_jobs (organization_id, site_id, dataset, format, from_date, to_date, status)
                    VALUES (?, ?, 'events', 'csv', ?, ?, 'running')""", organization, site, first, first);
        }

        // WHEN
        final int runs = scheduling.runDue();

        // THEN it stays due, without an export
        assertThat(runs).isZero();
        assertThat(jdbc.queryForObject("SELECT next_run_at < now() FROM export_schedules WHERE id = ?::uuid",
                Boolean.class, scheduleId)).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM export_jobs WHERE schedule_id = ?::uuid",
                Integer.class, scheduleId)).isZero();
    }

    @Test
    void shouldLimitAndCheckSchedules() throws Exception {
        // GIVEN
        final String viewer = member("viewer");
        final String admin = member("admin");
        final String stranger = signedUp("user-" + UUID.randomUUID(), "Mallory");
        final String path = "/api/v1/sites/" + site + "/export-schedules";
        final String valid = JSON.writeValueAsString(Map.of("dataset", "events", "format", "csv",
                "environment", "staging", "frequency", "monthly"));

        // THEN
        assertFieldError(send("POST", path, owner, JSON.writeValueAsString(Map.of("dataset", "events",
                "format", "csv", "frequency", "hourly"))), "/frequency");
        assertFieldError(send("POST", path, owner, JSON.writeValueAsString(Map.of("dataset", "events",
                "format", "csv", "frequency", "daily", "environment", "qa"))), "/environment");
        assertProblem(send("POST", path, viewer, valid), 403, "forbidden");
        assertProblem(send("POST", path, stranger, valid), 404, "not_found");
        assertProblem(send("GET", path, viewer, null), 403, "forbidden");
        final List<String> ids = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            final HttpResponse<String> response = send("POST", path, i == 0 ? admin : owner, valid);
            assertThat(response.statusCode()).as("schedule %d: %s", i, response.body()).isEqualTo(201);
            ids.add(json(response).get("id").asString());
        }
        assertProblem(send("POST", path, owner, valid), 409, "conflict");
        assertThat(json(send("GET", path, owner, null)).get("data")).hasSize(5);
        assertProblem(send("DELETE", "/api/v1/export-schedules/" + ids.get(0), viewer, null), 403, "forbidden");
        assertProblem(send("DELETE", "/api/v1/export-schedules/" + ids.get(0), stranger, null), 404, "not_found");
        assertThat(send("DELETE", "/api/v1/export-schedules/" + ids.get(0), admin, null).statusCode())
                .isEqualTo(204);
        assertProblem(send("DELETE", "/api/v1/export-schedules/" + ids.get(0), owner, null), 404, "not_found");
        assertThat(json(send("GET", path, owner, null)).get("data")).hasSize(4);
        assertThat(send("POST", path, owner, valid).statusCode()).isEqualTo(201);
        assertThat(jdbc.queryForList("SELECT action FROM audit_log WHERE target_id = ? ORDER BY id", String.class,
                site)).contains("export_schedule.deleted");
    }

    private void assertSameRows(final String source, final String key, final String format) {
        final List<Map<String, Object>> columns = clickHouse.queryForList("DESCRIBE (" + source + ")");
        final String structure = columns.stream().map(column -> column.get("name") + " " + column.get("type"))
                .collect(Collectors.joining(", "));
        final String file = "SELECT * FROM s3('" + TestObjectStorage.clickHouseUrl(key) + "', '"
                + TestObjectStorage.accessKeyId() + "', '" + TestObjectStorage.secretAccessKey() + "', '"
                + ("csv".equals(format) ? "CSVWithNames" : "Parquet") + "', '" + structure.replace("'", "\\'") + "')";
        assertThat(clickHouse.queryForObject("SELECT count() FROM (" + file + ")", Long.class)).as("rows in the file")
                .isEqualTo(clickHouse.queryForObject("SELECT count() FROM (" + source + ")", Long.class));
        assertThat(clickHouse.queryForObject("SELECT count() FROM (" + source + " EXCEPT " + file + ")", Long.class))
                .as("source rows missing from the file").isZero();
        assertThat(clickHouse.queryForObject("SELECT count() FROM (" + file + " EXCEPT " + source + ")", Long.class))
                .as("file rows not in the source").isZero();
    }

    private void event(final UUID siteId, final String environment, final LocalDate day, final String name,
            final Instant receivedAt, final @Nullable String columns, final @Nullable String values) {
        clickHouse.update("INSERT INTO events (site_id, environment, local_date, timestamp, received_at, event_id, name,"
                + " visitor_id, validation_status, ingest_version" + (columns == null ? "" : ", " + columns)
                + ") SELECT toUUID(?), ?, toDate(?), toDateTime64(?, 3, 'UTC'), toDateTime64(?, 3, 'UTC'),"
                + " generateUUIDv4(), ?, rand64(), 'valid', 'test'" + (values == null ? "" : ", " + values),
                siteId.toString(), environment, day.toString(), TIMESTAMP.format(receivedAt),
                TIMESTAMP.format(receivedAt), name);
    }

    private void session(final String environment, final LocalDate day, final int events) {
        clickHouse.update("""
                INSERT INTO sessions (local_date, site_id, environment, visitor_id, started_at, ended_at, events,
                    pageviews, hostname, entry_page, exit_page, channel, country_code)
                SELECT toDate(?), toUUID(?), ?, rand64(), toDateTime64(?, 3, 'UTC'), toDateTime64(?, 3, 'UTC'), ?, ?,
                    'shop.example.com', '/', '/checkout', 'direct', 'NL'
                """, day.toString(), site.toString(), environment, day + " 10:00:00.000", day + " 10:05:30.250",
                events, events);
    }

    private JsonNode awaitStatus(final String id, final String status) throws IOException, InterruptedException {
        final Instant deadline = Instant.now().plus(WAIT);
        JsonNode export = null;
        while (Instant.now().isBefore(deadline)) {
            export = json(send("GET", "/api/v1/exports/" + id, owner, null));
            if (status.equals(export.get("status").asString())) {
                return export;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("Export " + id + " is not " + status + ": " + export);
    }

    private JsonNode awaitEmail(final String to) throws IOException, InterruptedException {
        final Instant deadline = Instant.now().plus(WAIT);
        final String query = URLEncoder.encode("to:\"" + to + "\"", StandardCharsets.UTF_8);
        while (Instant.now().isBefore(deadline)) {
            final JsonNode found = mailpit("/api/v1/search?query=" + query);
            if (found.get("messages_count").asInt() > 0) {
                return mailpit("/api/v1/message/" + found.get("messages").get(0).get("ID").asString());
            }
            Thread.sleep(100);
        }
        throw new AssertionError("No email to " + to + " arrived within " + WAIT);
    }

    private JsonNode mailpit(final String path) throws IOException, InterruptedException {
        final URI uri = URI.create("http://" + MAILPIT.getHost() + ":" + MAILPIT.getMappedPort(8025) + path);
        return JSON.readTree(http.send(HttpRequest.newBuilder(uri).GET().build(),
                HttpResponse.BodyHandlers.ofString()).body());
    }

    private int status(final URI url) throws IOException, InterruptedException {
        return http.send(HttpRequest.newBuilder(url).GET().build(), HttpResponse.BodyHandlers.discarding())
                .statusCode();
    }

    private HttpResponse<String> create(final String token, final Map<String, ?> body)
            throws IOException, InterruptedException {
        return send("POST", "/api/v1/sites/" + site + "/exports", token, JSON.writeValueAsString(body));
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
