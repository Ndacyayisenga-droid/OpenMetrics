package com.openmetrics.stats;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.ClickHouse;
import com.openmetrics.identity.TestIdentityProvider;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import javax.sql.DataSource;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
 * Custom reports end to end (contracts/openapi.yaml, Reports tag, {@code stats/reports/{report_id}} and
 * {@code stats/report-preview}): saving, listing, changing and deleting them with the roles of the organization, the
 * allow-lists of their definitions, and golden comparisons of their numbers with the matching Stats API operations
 * over events inserted here. That other organizations cannot reach them is checked by
 * {@code TenantIsolationIntegrationTests}.
 *
 * <p>Requests commit in the server's threads, so the users of the test provider, everything they created and the
 * site's events are deleted after each test.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class ReportsIntegrationTests extends AbstractIntegrationTest {

    private static final TestIdentityProvider IDP = new TestIdentityProvider();

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @DynamicPropertySource
    static void identityProvider(final DynamicPropertyRegistry registry) {
        registry.add("openmetrics.identity.issuer", () -> TestIdentityProvider.ISSUER);
        registry.add("openmetrics.identity.audience", () -> TestIdentityProvider.AUDIENCE);
        registry.add("openmetrics.identity.jwk-set-uri", () -> IDP.url() + "/jwks");
        registry.add("openmetrics.identity.userinfo-uri", () -> IDP.url() + "/userinfo");
    }

    private final LocalDate today = LocalDate.now(StatsDataset.BERLIN);

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    @ClickHouse
    private DataSource clickHouse;

    /** The owner of {@link #organization}. */
    private String owner;

    private UUID organization;

    /** A site of {@link #organization}, in Europe/Berlin. */
    private String site;

    @BeforeEach
    void signUpOwnerWithASite() throws IOException, InterruptedException {
        owner = signedUp("Ada Lovelace");
        organization = UUID.fromString(json(send("GET", "/api/v1/organizations", owner, null))
                .get("data").get(0).get("id").asString());
        site = newSite();
    }

    @AfterEach
    void deleteUsersAndTheirData() {
        new JdbcTemplate(clickHouse).update("DELETE FROM events WHERE site_id = ?", site);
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

    @Nested
    class Saving {

        @Test
        void shouldSaveAReportWithItsDefaultsAndListThemSortedByName() throws IOException, InterruptedException {
            // GIVEN
            create(owner, "visits per day", definition("timeseries", null, List.of("visits"), "line"));

            // WHEN
            final HttpResponse<String> created = create(owner, "  By country ", Map.of("type", "breakdown",
                    "dimension", "country", "metrics", List.of("visitors", "pageviews"),
                    "filters", List.of("page:contains:/docs"), "range", Map.of("preset", "30d"), "chart", "bar"));

            // THEN
            assertThat(created.statusCode()).as("status code (%s)", created.body()).isEqualTo(201);
            final JsonNode report = json(created);
            assertThat(report.get("name").asString()).as("name, trimmed").isEqualTo("By country");
            final JsonNode definition = report.get("definition");
            assertThat(definition.get("limit").asInt()).as("default limit").isEqualTo(10);
            assertThat(definition.get("environment").asString()).as("default environment").isEqualTo("production");
            assertThat(texts(definition.get("metrics"))).as("metrics, in order")
                    .containsExactly("visitors", "pageviews");
            assertThat(texts(definition.get("filters"))).as("filters").containsExactly("page:contains:/docs");
            assertThat(definition.has("interval")).as("interval of a breakdown").isFalse();
            assertThat(report.get("editable").asBoolean()).as("editable by its creator").isTrue();
            final JsonNode list = json(send("GET", reports(), owner, null)).get("data");
            assertThat(names(list)).as("reports, sorted by name regardless of case")
                    .containsExactly("By country", "visits per day");
            assertThat(list.get(1).get("definition").get("interval").asString()).as("default interval")
                    .isEqualTo("day");
            assertThat(texts(list.get(1).get("definition").get("filters"))).as("no filters").isEmpty();
            final JsonNode read = json(send("GET", reports() + "/" + report.get("id").asString(), owner, null));
            assertThat(read).as("the report read by ID").isEqualTo(report);
        }

        @Test
        void shouldRenameAndChangeAReportAndRecordEveryChangeInTheAuditLog()
                throws IOException, InterruptedException {
            // GIVEN
            final JsonNode created = json(create(owner, "Countries", definition("breakdown", "country",
                    List.of("visitors"), "bar")));
            final String id = created.get("id").asString();

            // WHEN
            final HttpResponse<String> changed = send("PUT", reports() + "/" + id, owner, body("Top pages",
                    definition("breakdown", "page", List.of("pageviews"), "table")));
            final HttpResponse<String> deleted = send("DELETE", reports() + "/" + id, owner, null);

            // THEN
            assertThat(changed.statusCode()).as("status code of the change (%s)", changed.body()).isEqualTo(200);
            final JsonNode report = json(changed);
            assertThat(report.get("name").asString()).as("new name").isEqualTo("Top pages");
            assertThat(report.get("definition").get("dimension").asString()).as("new dimension").isEqualTo("page");
            assertThat(report.get("created_at").asString()).as("created at, unchanged")
                    .isEqualTo(created.get("created_at").asString());
            assertThat(deleted.statusCode()).as("status code of the deletion").isEqualTo(204);
            assertThat(send("GET", reports() + "/" + id, owner, null).statusCode()).as("deleted report")
                    .isEqualTo(404);
            assertThat(jdbc.queryForList("""
                    SELECT action || ' ' || (details ->> 'report_id') FROM audit_log
                    WHERE organization_id = ? AND target_type = 'site' AND target_id = ? AND action LIKE 'report.%'
                    ORDER BY id
                    """, String.class, organization, UUID.fromString(site)))
                    .as("audit records of the site")
                    .containsExactly("report.created " + id, "report.updated " + id, "report.deleted " + id);
        }

        @Test
        void shouldRefuseANameTheSiteAlreadyHasInAnotherCase() throws IOException, InterruptedException {
            // GIVEN
            create(owner, "Countries", definition("breakdown", "country", List.of("visitors"), "bar"));
            final String other = json(create(owner, "Pages", definition("breakdown", "page", List.of("visitors"),
                    "bar"))).get("id").asString();

            // WHEN
            final HttpResponse<String> created = create(owner, "COUNTRIES", definition("totals", null,
                    List.of("visitors"), "number"));
            final HttpResponse<String> renamed = send("PUT", reports() + "/" + other, owner, body("countries",
                    definition("breakdown", "page", List.of("visitors"), "bar")));

            // THEN
            assertThat(List.of(created.statusCode(), renamed.statusCode())).as("status codes").containsExactly(409, 409);
            assertThat(json(created).get("code").asString()).as("code").isEqualTo("conflict");
        }

        @Test
        void shouldRefuseTheHundredAndFirstReport() throws IOException, InterruptedException {
            // GIVEN a hundred reports
            for (int i = 0; i < Reports.MAX_REPORTS; i++) {
                jdbc.update("""
                        INSERT INTO report_definitions (site_id, name, type, metrics, filters, range_preset,
                            environment, chart)
                        VALUES (?, ?, 'totals', '{visitors}', '{}', '30d', 'production', 'number')
                        """, UUID.fromString(site), "Report " + i);
            }

            // WHEN
            final HttpResponse<String> created = create(owner, "One more", definition("totals", null,
                    List.of("visitors"), "number"));

            // THEN
            assertThat(created.statusCode()).as("status code (%s)", created.body()).isEqualTo(409);
            assertThat(json(send("GET", reports(), owner, null)).get("data").size()).as("reports")
                    .isEqualTo(Reports.MAX_REPORTS);
        }

        @Test
        void shouldLetMembersSaveReportsAndChangeOnlyTheirOwnWhileAdminsChangeAny()
                throws IOException, InterruptedException {
            // GIVEN
            final String ownersReport = json(create(owner, "Owner's", definition("totals", null,
                    List.of("visitors"), "number"))).get("id").asString();
            final String viewer = member("viewer");
            final String admin = member("admin");

            // WHEN
            final HttpResponse<String> saved = create(viewer, "Viewer's", definition("totals", null,
                    List.of("pageviews"), "number"));
            final String viewersReport = json(saved).get("id").asString();
            final JsonNode viewersList = json(send("GET", reports(), viewer, null)).get("data");
            final HttpResponse<String> changeOthers = send("PUT", reports() + "/" + ownersReport, viewer,
                    body("Taken", definition("totals", null, List.of("visitors"), "number")));
            final HttpResponse<String> deleteOthers = send("DELETE", reports() + "/" + ownersReport, viewer, null);
            final HttpResponse<String> changeOwn = send("PUT", reports() + "/" + viewersReport, viewer,
                    body("Viewer's renamed", definition("totals", null, List.of("pageviews"), "table")));
            final HttpResponse<String> adminDeletes = send("DELETE", reports() + "/" + viewersReport, admin, null);

            // THEN
            assertThat(saved.statusCode()).as("status code of the viewer's save (%s)", saved.body()).isEqualTo(201);
            assertThat(editable(viewersList)).as("what the viewer may change")
                    .containsExactly("Owner's false", "Viewer's true");
            assertThat(List.of(changeOthers.statusCode(), deleteOthers.statusCode()))
                    .as("status codes of changing and deleting the owner's report").containsExactly(403, 403);
            assertThat(json(changeOthers).get("code").asString()).as("code").isEqualTo("forbidden");
            assertThat(changeOwn.statusCode()).as("status code of changing their own (%s)", changeOwn.body())
                    .isEqualTo(200);
            assertThat(adminDeletes.statusCode()).as("status code of the admin's deletion").isEqualTo(204);
            assertThat(names(json(send("GET", reports(), owner, null)).get("data"))).as("reports left")
                    .containsExactly("Owner's");
        }

        @Test
        void shouldAnswerNotFoundForAReportOfAnotherSite() throws IOException, InterruptedException {
            // GIVEN
            final String other = newSite();
            final String id = json(send("POST", "/api/v1/sites/" + other + "/reports", owner, body("Elsewhere",
                    definition("totals", null, List.of("visitors"), "number")))).get("id").asString();

            // WHEN
            final HttpResponse<String> read = send("GET", reports() + "/" + id, owner, null);
            final HttpResponse<String> changed = send("PUT", reports() + "/" + id, owner, body("Moved",
                    definition("totals", null, List.of("visitors"), "number")));
            final HttpResponse<String> deleted = send("DELETE", reports() + "/" + id, owner, null);
            final HttpResponse<String> results = send("GET", "/api/v1/sites/" + site + "/stats/reports/" + id,
                    owner, null);

            // THEN
            assertThat(List.of(read.statusCode(), changed.statusCode(), deleted.statusCode(), results.statusCode()))
                    .as("status codes").containsExactly(404, 404, 404, 404);
            assertThat(json(results).get("code").asString()).as("code of the results").isEqualTo("not_found");
        }
    }

    @Nested
    class AllowLists {

        @ParameterizedTest(name = "{0}")
        @CsvSource(delimiter = '|', textBlock = """
                a metric a breakdown does not count       | {"type":"breakdown","dimension":"page","metrics":["visitors","bounce_rate"],"range":{"preset":"30d"},"chart":"bar"}         | /definition/metrics/1 | out_of_range
                a metric a time series does not show      | {"type":"timeseries","metrics":["visit_duration"],"range":{"preset":"30d"},"chart":"line"}                                  | /definition/metrics/0 | out_of_range
                a breakdown without a dimension           | {"type":"breakdown","metrics":["visitors"],"range":{"preset":"30d"},"chart":"bar"}                                          | /definition/dimension | required
                a dimension on totals                     | {"type":"totals","dimension":"page","metrics":["visitors"],"range":{"preset":"30d"},"chart":"number"}                       | /definition/dimension | out_of_range
                an interval on a breakdown                | {"type":"breakdown","dimension":"page","interval":"day","metrics":["visitors"],"range":{"preset":"30d"},"chart":"bar"}      | /definition/interval  | out_of_range
                a limit on a time series                  | {"type":"timeseries","limit":5,"metrics":["visitors"],"range":{"preset":"30d"},"chart":"line"}                              | /definition/limit     | out_of_range
                a chart totals are not drawn as           | {"type":"totals","metrics":["visitors"],"range":{"preset":"30d"},"chart":"line"}                                            | /definition/chart     | out_of_range
                a chart a breakdown is not drawn as       | {"type":"breakdown","dimension":"page","metrics":["visitors"],"range":{"preset":"30d"},"chart":"number"}                    | /definition/chart     | out_of_range
                an unknown filter operator                | {"type":"totals","metrics":["visitors"],"filters":["country:near:DE"],"range":{"preset":"30d"},"chart":"number"}            | /definition/filters/0 | invalid_format
                an unknown filter dimension               | {"type":"totals","metrics":["visitors"],"filters":["page:is:/","planet:is:Mars"],"range":{"preset":"30d"},"chart":"number"} | /definition/filters/1 | invalid_format
                hours over 30 days                        | {"type":"timeseries","interval":"hour","metrics":["visitors"],"range":{"preset":"30d"},"chart":"line"}                      | /definition/interval  | out_of_range
                hours over a custom range of 8 days       | {"type":"timeseries","interval":"hour","metrics":["visitors"],"range":{"preset":"custom","from":"2026-12-01","to":"2026-12-08"},"chart":"line"} | /definition/interval | out_of_range
                a custom range without from               | {"type":"totals","metrics":["visitors"],"range":{"preset":"custom","to":"2026-12-08"},"chart":"number"}                     | /definition/range/from | required
                a custom range that ends before it starts | {"type":"totals","metrics":["visitors"],"range":{"preset":"custom","from":"2026-12-08","to":"2026-12-01"},"chart":"number"} | /definition/range/to  | out_of_range
                dates with a preset                       | {"type":"totals","metrics":["visitors"],"range":{"preset":"7d","from":"2026-12-01"},"chart":"number"}                      | /definition/range/from | out_of_range
                a custom range before the retention period | {"type":"totals","metrics":["visitors"],"range":{"preset":"custom","from":"2020-01-01","to":"2020-01-31"},"chart":"number"} | /definition/range/from | out_of_range
                an environment the site does not have     | {"type":"totals","metrics":["visitors"],"range":{"preset":"30d"},"environment":"staging","chart":"number"}                  | /definition/environment | out_of_range
                """)
        void shouldRefuseWhatTheTypeDoesNotAllow(final String label, final String definition, final String pointer,
                final String code) throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> created = send("POST", reports(), owner,
                    "{\"name\":\"Refused\",\"definition\":" + definition + "}");
            final HttpResponse<String> previewed = send("POST", "/api/v1/sites/" + site + "/stats/report-preview",
                    owner, definition);

            // THEN
            assertThat(created.statusCode()).as("status code of saving (%s)", created.body()).isEqualTo(422);
            final JsonNode errors = json(created).get("errors");
            assertThat(pointers(errors)).as("pointers").contains(pointer);
            assertThat(errors.findValuesAsString("code")).as("codes").contains(code);
            assertThat(previewed.statusCode()).as("status code of the preview (%s)", previewed.body())
                    .isEqualTo(422);
            assertThat(pointers(json(previewed).get("errors"))).as("pointers of the preview, relative to the body")
                    .contains(pointer.substring("/definition".length()));
            assertThat(json(send("GET", reports(), owner, null)).get("data").size()).as("reports").isZero();
        }

        @Test
        void shouldListEveryRefusedMemberAtOnce() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> created = create(owner, "Refused", Map.of("type", "totals",
                    "dimension", "page", "metrics", List.of("visitors"), "filters", List.of("planet:is:Mars"),
                    "range", Map.of("preset", "30d"), "chart", "bar"));

            // THEN
            assertThat(created.statusCode()).as("status code").isEqualTo(422);
            assertThat(pointers(json(created).get("errors"))).as("pointers")
                    .containsExactly("/definition/dimension", "/definition/filters/0", "/definition/chart");
        }

        @Test
        void shouldRefuseAnUnknownMetricOrMember() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> metric = send("POST", reports(), owner, """
                    {"name":"Refused","definition":{"type":"totals","metrics":["revenue"],"range":{"preset":"30d"},"chart":"number"}}
                    """);
            final HttpResponse<String> member = send("POST", reports(), owner, """
                    {"name":"Refused","definition":{"type":"totals","metrics":["visitors"],"range":{"preset":"30d"},"chart":"number","sql":"1"}}
                    """);

            // THEN
            assertThat(List.of(metric.statusCode(), member.statusCode())).as("status codes").containsExactly(422, 422);
            assertThat(json(member).get("errors").get(0).get("code").asString()).as("code of the unknown member")
                    .isEqualTo("unknown_member");
        }

        @Test
        void shouldAllowHoursOverSevenDaysAndAnEnvironmentTheSiteHas() throws IOException, InterruptedException {
            // GIVEN
            jdbc.update("INSERT INTO environments (site_id, name) VALUES (?, 'staging')", UUID.fromString(site));

            // WHEN
            final HttpResponse<String> created = create(owner, "Hourly staging", Map.of("type", "timeseries",
                    "interval", "hour", "metrics", List.of("visitors"), "range", Map.of("preset", "custom",
                            "from", today.minusDays(6).toString(), "to", today.toString()),
                    "environment", "staging", "chart", "bar"));

            // THEN
            assertThat(created.statusCode()).as("status code (%s)", created.body()).isEqualTo(201);
        }
    }

    /**
     * Golden comparisons: a report's numbers are those of the matching Stats API operation with the same parameters,
     * over events of the last days in Europe/Berlin:
     * <ul>
     * <li>visitor 1 (DE), three days ago: 10:00 /, 10:01 /docs, 10:02 signup;</li>
     * <li>visitor 2 (DE), two days ago: 09:00 /docs, a bounce;</li>
     * <li>visitor 3 (US), two days ago: 15:00 /, 15:03 /pricing;</li>
     * <li>visitor 4 (FR), yesterday: 08:00 /pricing, a bounce.</li>
     * </ul>
     * Unfiltered queries of recent days may read rollups that other tests have built, without these events; the
     * comparisons hold either way, and the tests that also check numbers filter by {@link #EVERY_PAGE}, which makes
     * the queries read raw events.
     */
    @Nested
    class Results {

        /** A filter every event here matches. */
        private static final String EVERY_PAGE = "page:contains:/";

        @BeforeEach
        void insertEvents() {
            event(1, today.minusDays(3), "10:00", "pageview", "/", "DE");
            event(1, today.minusDays(3), "10:01", "pageview", "/docs", "DE");
            event(1, today.minusDays(3), "10:02", "signup", "/docs", "DE");
            event(2, today.minusDays(2), "09:00", "pageview", "/docs", "DE");
            event(3, today.minusDays(2), "15:00", "pageview", "/", "US");
            event(3, today.minusDays(2), "15:03", "pageview", "/pricing", "US");
            event(4, today.minusDays(1), "08:00", "pageview", "/pricing", "FR");
        }

        @Test
        void shouldGiveTheTotalsOfTheAggregateOperation() throws IOException, InterruptedException {
            // GIVEN every metric, filtered to Germany
            final List<String> metrics = List.of("pageviews", "visitors", "average_daily_visitors", "custom_events",
                    "visits", "bounce_rate", "visit_duration", "views_per_visit");
            final Map<String, Object> definition = new LinkedHashMap<>(definition("totals", null, metrics,
                    "number"));
            definition.put("filters", List.of("country:is:DE"));

            // WHEN
            final JsonNode results = saveAndRun(definition);
            final JsonNode standard = stats("aggregate", "range=30d&filter=country:is:DE&metrics="
                    + String.join(",", metrics));

            // THEN
            assertThat(results.get("aggregate")).as("the report's totals").isEqualTo(standard);
            assertThat(standard.get("results").get("visitors").get("value").asLong()).as("visitors in Germany")
                    .isEqualTo(2);
            assertThat(standard.get("results").get("custom_events").get("value").asLong()).as("custom events")
                    .isOne();
            assertThat(results.has("timeseries") || results.has("breakdown")).as("other results").isFalse();
        }

        @Test
        void shouldGiveThePointsOfTheTimeseriesOperation() throws IOException, InterruptedException {
            // GIVEN
            final List<String> metrics = List.of("pageviews", "visitors", "custom_events", "visits", "bounce_rate");
            final Map<String, Object> definition = new LinkedHashMap<>(definition("timeseries", null, metrics,
                    "line"));
            definition.put("filters", List.of(EVERY_PAGE));

            // WHEN
            final JsonNode results = saveAndRun(definition);
            final JsonNode standard = stats("timeseries", "range=30d&interval=day&filter=" + EVERY_PAGE + "&metrics="
                    + String.join(",", metrics));

            // THEN
            assertThat(results.get("timeseries")).as("the report's points").isEqualTo(standard);
            assertThat(standard.get("points").size()).as("points of 30 days").isEqualTo(30);
            long pageviews = 0;
            for (final JsonNode point : standard.get("points")) {
                pageviews += point.get("pageviews").asLong();
            }
            assertThat(pageviews).as("pageviews over the points").isEqualTo(6);
        }

        @Test
        void shouldGiveTheHoursOfTheTimeseriesOperation() throws IOException, InterruptedException {
            // GIVEN
            final Map<String, Object> definition = new LinkedHashMap<>(definition("timeseries", null,
                    List.of("visitors", "pageviews"), "bar"));
            definition.put("interval", "hour");
            definition.put("range", Map.of("preset", "7d"));

            // WHEN
            final JsonNode results = saveAndRun(definition);
            final JsonNode standard = stats("timeseries", "range=7d&interval=hour&metrics=visitors,pageviews");

            // THEN
            assertThat(results.get("timeseries")).as("the report's hours").isEqualTo(standard);
            assertThat(standard.get("interval").asString()).as("interval").isEqualTo("hour");
        }

        @Test
        void shouldGiveTheFirstPageOfTheBreakdownOperation() throws IOException, InterruptedException {
            // GIVEN the two top countries
            final Map<String, Object> definition = new LinkedHashMap<>(definition("breakdown", "country",
                    List.of("visitors", "pageviews"), "bar"));
            definition.put("limit", 2);
            definition.put("filters", List.of(EVERY_PAGE));

            // WHEN
            final JsonNode results = saveAndRun(definition);
            final JsonNode standard = stats("breakdown", "range=30d&dimension=country&limit=2&filter=" + EVERY_PAGE);

            // THEN
            assertThat(results.get("breakdown")).as("the report's rows").isEqualTo(standard);
            assertThat(standard.get("rows").get(0).get("value").asString()).as("top country").isEqualTo("DE");
            assertThat(standard.get("next_cursor").isNull()).as("a next page").isFalse();
        }

        @Test
        void shouldGiveTheBreakdownOfACustomRange() throws IOException, InterruptedException {
            // GIVEN the pages of two days ago only
            final String day = today.minusDays(2).toString();
            final Map<String, Object> definition = new LinkedHashMap<>(definition("breakdown", "page",
                    List.of("pageviews"), "table"));
            definition.put("range", Map.of("preset", "custom", "from", day, "to", day));
            definition.put("filters", List.of(EVERY_PAGE));

            // WHEN
            final JsonNode results = saveAndRun(definition);
            final JsonNode standard = stats("breakdown", "range=custom&from=" + day + "&to=" + day
                    + "&dimension=page&limit=10&filter=" + EVERY_PAGE);

            // THEN
            assertThat(results.get("breakdown")).as("the report's rows").isEqualTo(standard);
            assertThat(standard.get("rows").size()).as("pages of that day").isEqualTo(3);
        }

        @Test
        void shouldGiveThePreviewTheNumbersOfTheSavedReport() throws IOException, InterruptedException {
            // GIVEN
            final Map<String, Object> definition = definition("breakdown", "page", List.of("visitors"), "bar");
            final JsonNode saved = json(create(owner, "Pages", definition));

            // WHEN
            final HttpResponse<String> previewed = send("POST", "/api/v1/sites/" + site + "/stats/report-preview",
                    owner, JSON.writeValueAsString(definition));
            final JsonNode results = json(send("GET", "/api/v1/sites/" + site + "/stats/reports/"
                    + saved.get("id").asString(), owner, null));

            // THEN
            assertThat(previewed.statusCode()).as("status code of the preview (%s)", previewed.body())
                    .isEqualTo(200);
            final JsonNode preview = json(previewed);
            assertThat(preview.has("report_id") || preview.has("name")).as("report of a preview").isFalse();
            assertThat(preview.get("definition")).as("definition of the preview").isEqualTo(saved.get("definition"));
            assertThat(preview.get("breakdown")).as("rows of the preview").isEqualTo(results.get("breakdown"));
            assertThat(results.get("report_id").asString()).as("report of the results")
                    .isEqualTo(saved.get("id").asString());
            assertThat(results.get("name").asString()).as("name of the results").isEqualTo("Pages");
            assertThat(json(send("GET", reports(), owner, null)).get("data").size()).as("reports after the preview")
                    .isOne();
        }

        @Test
        void shouldLetViewersReadTheNumbersOfAnyReport() throws IOException, InterruptedException {
            // GIVEN
            final Map<String, Object> definition = new LinkedHashMap<>(definition("totals", null,
                    List.of("visitors"), "number"));
            definition.put("filters", List.of(EVERY_PAGE));
            final String id = json(create(owner, "Totals", definition)).get("id").asString();
            final String viewer = member("viewer");

            // WHEN
            final HttpResponse<String> results = send("GET", "/api/v1/sites/" + site + "/stats/reports/" + id,
                    viewer, null);

            // THEN
            assertThat(results.statusCode()).as("status code (%s)", results.body()).isEqualTo(200);
            assertThat(json(results).get("aggregate").get("results").get("visitors").get("value").asLong())
                    .as("visitors").isEqualTo(4);
        }

        @Test
        void shouldReportASavedRangeThatLeftTheRetentionPeriod() throws IOException, InterruptedException {
            // GIVEN a custom range saved a year ago, when the site kept 24 months
            final String day = today.minusMonths(13).toString();
            final Map<String, Object> definition = new LinkedHashMap<>(definition("totals", null,
                    List.of("visitors"), "number"));
            definition.put("range", Map.of("preset", "custom", "from", day, "to", day));
            final String id = json(create(owner, "Last year", definition)).get("id").asString();
            jdbc.update("UPDATE sites SET retention_months = 12 WHERE id = ?", UUID.fromString(site));

            // WHEN
            final HttpResponse<String> results = send("GET", "/api/v1/sites/" + site + "/stats/reports/" + id,
                    owner, null);

            // THEN
            assertThat(results.statusCode()).as("status code (%s)", results.body()).isEqualTo(422);
            assertThat(pointers(json(results).get("errors"))).as("pointers").containsExactly("/definition/range/from");
        }

        private JsonNode saveAndRun(final Map<String, Object> definition) throws IOException, InterruptedException {
            final HttpResponse<String> created = create(owner, "Report " + UUID.randomUUID(), definition);
            assertThat(created.statusCode()).as("status code of saving (%s)", created.body()).isEqualTo(201);
            final HttpResponse<String> results = send("GET", "/api/v1/sites/" + site + "/stats/reports/"
                    + json(created).get("id").asString(), owner, null);
            assertThat(results.statusCode()).as("status code of the results (%s)", results.body()).isEqualTo(200);
            return json(results);
        }

        private JsonNode stats(final String operation, final String query) throws IOException, InterruptedException {
            final String encoded = List.of(query.split("&")).stream().map(pair -> {
                final String[] parts = pair.split("=", 2);
                return parts[0] + "=" + URLEncoder.encode(parts[1], StandardCharsets.UTF_8);
            }).collect(Collectors.joining("&"));
            final HttpResponse<String> response = send("GET", "/api/v1/sites/" + site + "/stats/" + operation + "?"
                    + encoded, owner, null);
            assertThat(response.statusCode()).as("status code of stats/%s (%s)", operation, response.body())
                    .isEqualTo(200);
            return json(response);
        }

        private void event(final long visitor, final LocalDate date, final String time, final String name,
                final String path, final String country) {
            final String at = date.atTime(LocalTime.parse(time)).atZone(StatsDataset.BERLIN).toInstant().toString()
                    .replace("T", " ").replace("Z", "");
            new JdbcTemplate(clickHouse).update("""
                    INSERT INTO events (site_id, environment, local_date, timestamp, received_at, event_id, name,
                        visitor_id, hostname, pathname, country_code, validation_status, ingest_version)
                    VALUES (?, 'production', ?, ?, ?, ?, ?, ?, 'shop.example.com', ?, ?, 'unvalidated', 'test')
                    """, site, date.toString(), at, at, UUID.randomUUID().toString(), name, visitor, path, country);
        }
    }

    private String reports() {
        return "/api/v1/sites/" + site + "/reports";
    }

    private static Map<String, Object> definition(final String type, final @Nullable String dimension,
            final List<String> metrics, final String chart) {
        final Map<String, Object> definition = new LinkedHashMap<>();
        definition.put("type", type);
        if (dimension != null) {
            definition.put("dimension", dimension);
        }
        definition.put("metrics", metrics);
        definition.put("range", Map.of("preset", "30d"));
        definition.put("chart", chart);
        return definition;
    }

    private static String body(final String name, final Map<String, Object> definition) {
        return JSON.writeValueAsString(Map.of("name", name, "definition", definition));
    }

    private HttpResponse<String> create(final String token, final String name, final Map<String, Object> definition)
            throws IOException, InterruptedException {
        return send("POST", reports(), token, body(name, definition));
    }

    private String newSite() throws IOException, InterruptedException {
        final HttpResponse<String> created = send("POST", "/api/v1/organizations/" + organization + "/sites", owner,
                JSON.writeValueAsString(Map.of("name", "Shop", "timezone", "Europe/Berlin", "hostnames",
                        List.of("reports-" + UUID.randomUUID().toString().substring(0, 8) + ".example.com"))));
        assertThat(created.statusCode()).as("status code of creating the site (%s)", created.body()).isEqualTo(201);
        return json(created).get("id").asString();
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
        jdbc.update("INSERT INTO memberships (organization_id, user_id, role) VALUES (?, ?, ?)", organization, user,
                role);
        return token;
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

    private static List<String> texts(final JsonNode array) {
        final List<String> texts = new ArrayList<>();
        array.forEach(node -> texts.add(node.asString()));
        return texts;
    }

    private static List<String> pointers(final JsonNode errors) {
        final List<String> pointers = new ArrayList<>();
        errors.forEach(error -> pointers.add(error.get("pointer").asString()));
        return pointers;
    }

    private static List<String> names(final JsonNode reports) {
        final List<String> names = new ArrayList<>();
        reports.forEach(report -> names.add(report.get("name").asString()));
        return names;
    }

    private static List<String> editable(final JsonNode reports) {
        final List<String> editable = new ArrayList<>();
        reports.forEach(report -> editable.add(report.get("name").asString() + " "
                + report.get("editable").asBoolean()));
        return editable;
    }
}
