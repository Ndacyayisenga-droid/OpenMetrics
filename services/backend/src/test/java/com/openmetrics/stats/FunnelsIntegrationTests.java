package com.openmetrics.stats;

import static com.openmetrics.ValidationFailedAssertions.assertValidationFailed;
import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.ClickHouse;
import com.openmetrics.identity.TestIdentityProvider;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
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
 * Funnels end to end (contracts/openapi.yaml, Funnels tag, and {@code stats/funnels/{funnel_id}}): creating,
 * listing, changing and deleting them with the roles of the organization, and the visits at each step over events
 * inserted here. That other organizations cannot reach them is checked by {@code TenantIsolationIntegrationTests}.
 *
 * <p>Requests commit in the server's threads, so the users of the test provider, everything they created and the
 * site's events are deleted after each test.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class FunnelsIntegrationTests extends AbstractIntegrationTest {

    private static final TestIdentityProvider IDP = new TestIdentityProvider();

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** Home page, then a pricing page, then a signup. */
    private static final String SIGNUP_FUNNEL = funnel("Signup", step("pageview", "/"), step("pageview", "/pri*"),
            step("event", "signup"));

    @DynamicPropertySource
    static void identityProvider(final DynamicPropertyRegistry registry) {
        registry.add("openmetrics.identity.issuer", () -> TestIdentityProvider.ISSUER);
        registry.add("openmetrics.identity.audience", () -> TestIdentityProvider.AUDIENCE);
        registry.add("openmetrics.identity.jwk-set-uri", () -> IDP.url() + "/jwks");
        registry.add("openmetrics.identity.userinfo-uri", () -> IDP.url() + "/userinfo");
    }

    /** Within the retention period; old enough for the rollups to have nothing to do with it. */
    private final LocalDate first = LocalDate.now(StatsDataset.BERLIN).minusDays(100);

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

    /** A site of {@link #organization}. */
    private String site;

    @BeforeEach
    void signUpOwnerWithASite() throws IOException, InterruptedException {
        owner = signedUp("Ada Lovelace");
        organization = UUID.fromString(json(send("GET", "/api/v1/organizations", owner, null))
                .get("data").get(0).get("id").asString());
        site = newSite("Shop", "Europe/Berlin");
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
    class Managing {

        @Test
        void shouldCreateFunnelsWithTheirStepsAndListThemSortedByName() throws IOException, InterruptedException {
            // GIVEN
            create(owner, funnel("signup", step("pageview", "/"), step("event", "signup")));

            // WHEN
            final HttpResponse<String> created = create(owner, funnel("  Checkout ", step("pageview", "/cart"),
                    step("pageview", "/checkout/*"), step("event", "purchase")));

            // THEN
            assertThat(created.statusCode()).as("status code (%s)", created.body()).isEqualTo(201);
            final JsonNode funnel = json(created);
            assertThat(funnel.get("name").asString()).as("name, trimmed").isEqualTo("Checkout");
            assertThat(steps(funnel)).as("steps in order")
                    .containsExactly("pageview /cart null", "pageview /checkout/* null", "event null purchase");
            assertThat(funnel.get("created_at").asString()).as("created at").isNotBlank();
            final JsonNode list = json(send("GET", funnels(), owner, null)).get("data");
            assertThat(names(list)).as("funnels, sorted by name regardless of case")
                    .containsExactly("Checkout", "signup");
            assertThat(steps(list.get(1))).as("steps of the listed funnel")
                    .containsExactly("pageview / null", "event null signup");
        }

        @Test
        void shouldReplaceTheStepsAndRecordEveryChangeInTheAuditLog() throws IOException, InterruptedException {
            // GIVEN
            final String id = json(create(owner, SIGNUP_FUNNEL)).get("id").asString();

            // WHEN
            final HttpResponse<String> changed = send("PUT", funnels() + "/" + id, owner,
                    funnel("Pricing to signup", step("pageview", "/pricing"), step("event", "signup")));
            final JsonNode listed = json(send("GET", funnels(), owner, null)).get("data");
            final HttpResponse<String> deleted = send("DELETE", funnels() + "/" + id, owner, null);

            // THEN
            assertThat(changed.statusCode()).as("status code of the change (%s)", changed.body()).isEqualTo(200);
            assertThat(json(changed).get("id").asString()).as("id").isEqualTo(id);
            assertThat(steps(json(changed))).as("the new steps only")
                    .containsExactly("pageview /pricing null", "event null signup");
            assertThat(steps(listed.get(0))).as("the stored steps")
                    .containsExactly("pageview /pricing null", "event null signup");
            assertThat(deleted.statusCode()).as("status code of the deletion").isEqualTo(204);
            assertThat(json(send("GET", funnels(), owner, null)).get("data").size()).as("funnels left").isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM funnel_steps WHERE funnel_id = ?", Integer.class,
                    UUID.fromString(id))).as("steps left").isZero();
            assertThat(jdbc.queryForList("""
                    SELECT action || ' ' || (details ->> 'funnel_id') FROM audit_log
                    WHERE organization_id = ? AND target_id = ? ORDER BY occurred_at, id
                    """, String.class, organization, UUID.fromString(site)))
                    .as("audit records of the site")
                    .contains("funnel.created " + id, "funnel.updated " + id, "funnel.deleted " + id);
        }

        @Test
        void shouldLetViewersListAndReadButNotChangeFunnels() throws IOException, InterruptedException {
            // GIVEN
            final String id = json(create(owner, SIGNUP_FUNNEL)).get("id").asString();
            final String viewer = member("viewer");
            final String admin = member("admin");

            // WHEN
            final HttpResponse<String> listed = send("GET", funnels(), viewer, null);
            final HttpResponse<String> read = send("GET", "/api/v1/sites/" + site + "/stats/funnels/" + id, viewer,
                    null);
            final HttpResponse<String> created = create(viewer, SIGNUP_FUNNEL.replace("Signup", "Viewer's"));
            final HttpResponse<String> changed = send("PUT", funnels() + "/" + id, viewer, SIGNUP_FUNNEL);
            final HttpResponse<String> deleted = send("DELETE", funnels() + "/" + id, viewer, null);
            final HttpResponse<String> byAdmin = send("PUT", funnels() + "/" + id, admin,
                    SIGNUP_FUNNEL.replace("Signup", "Renamed"));

            // THEN
            assertThat(List.of(listed.statusCode(), read.statusCode())).as("status codes of the viewer's reads")
                    .containsExactly(200, 200);
            assertThat(names(json(listed).get("data"))).as("funnels the viewer sees").containsExactly("Signup");
            assertThat(List.of(created.statusCode(), changed.statusCode(), deleted.statusCode()))
                    .as("status codes of the viewer's creation, change and deletion").containsExactly(403, 403, 403);
            assertThat(json(created).get("code").asString()).as("code").isEqualTo("forbidden");
            assertThat(byAdmin.statusCode()).as("status code of the admin's change (%s)", byAdmin.body())
                    .isEqualTo(200);
        }

        @Test
        void shouldRefuseANameTheSiteAlreadyHasInAnotherCase() throws IOException, InterruptedException {
            // GIVEN
            create(owner, SIGNUP_FUNNEL);
            final String other = json(create(owner, SIGNUP_FUNNEL.replace("Signup", "Other"))).get("id").asString();

            // WHEN
            final HttpResponse<String> created = create(owner, SIGNUP_FUNNEL.replace("Signup", "SIGNUP"));
            final HttpResponse<String> renamed = send("PUT", funnels() + "/" + other, owner,
                    SIGNUP_FUNNEL.replace("Signup", "signup"));

            // THEN
            assertThat(List.of(created.statusCode(), renamed.statusCode())).as("status codes")
                    .containsExactly(409, 409);
            assertThat(json(created).get("code").asString()).as("code").isEqualTo("conflict");
            assertThat(steps(json(send("GET", funnels(), owner, null)).get("data").get(1)))
                    .as("the other funnel's steps, unchanged by the refused rename").hasSize(3);
        }

        @Test
        void shouldRefuseTheTwentyFirstFunnel() throws IOException, InterruptedException {
            // GIVEN
            for (final int index : IntStream.range(0, Funnels.MAX_FUNNELS).toArray()) {
                assertThat(create(owner, SIGNUP_FUNNEL.replace("Signup", "Funnel " + index)).statusCode())
                        .as("status code of funnel %d", index).isEqualTo(201);
            }

            // WHEN
            final HttpResponse<String> response = create(owner, SIGNUP_FUNNEL.replace("Signup", "One more"));

            // THEN
            assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(409);
        }

        @ParameterizedTest(name = "{0}")
        @CsvSource(textBlock = """
                one step,                                '"name":"F","steps":[{"type":"pageview","path":"/"}]',                                                  /steps
                a pageview step without a path,          '"name":"F","steps":[{"type":"pageview","path":"/"},{"type":"pageview"}]',                              /steps/1/path
                a pageview step with an event name,      '"name":"F","steps":[{"type":"pageview","path":"/","event_name":"a"},{"type":"event","event_name":"b"}]', /steps/0/event_name
                an event step without an event name,     '"name":"F","steps":[{"type":"pageview","path":"/"},{"type":"event"}]',                                 /steps/1/event_name
                an event step with a path,               '"name":"F","steps":[{"type":"pageview","path":"/"},{"type":"event","event_name":"b","path":"/b"}]',    /steps/1/path
                the pageview event,                      '"name":"F","steps":[{"type":"pageview","path":"/"},{"type":"event","event_name":"pageview"}]',         /steps/1/event_name
                a path without a slash,                  '"name":"F","steps":[{"type":"pageview","path":"pricing"},{"type":"pageview","path":"/"}]',             /steps/0/path
                a name of spaces,                        '"name":"   ","steps":[{"type":"pageview","path":"/"},{"type":"pageview","path":"/a"}]',                /name
                """)
        void shouldRefuseAnInvalidFunnel(final String label, final String members, final String pointer)
                throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> response = create(owner, "{" + members + "}");

            // THEN
            assertThat(response.statusCode()).as("status code of %s (%s)", label, response.body()).isEqualTo(422);
            assertThat(pointers(assertValidationFailed(response.body()))).as("pointers of %s", label)
                    .containsExactly(pointer);
        }

        @Test
        void shouldRefuseNineSteps() throws IOException, InterruptedException {
            // GIVEN
            final String[] steps = IntStream.range(0, Funnels.MAX_STEPS + 1).mapToObj(i -> step("pageview", "/" + i))
                    .toArray(String[]::new);

            // WHEN
            final HttpResponse<String> response = create(owner, funnel("Long", steps));

            // THEN
            assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(422);
            assertThat(pointers(assertValidationFailed(response.body()))).as("pointers").containsExactly("/steps");
        }

        @Test
        void shouldAnswerNotFoundForAFunnelOfAnotherSite() throws IOException, InterruptedException {
            // GIVEN
            final String id = json(create(owner, SIGNUP_FUNNEL)).get("id").asString();
            final String otherSite = newSite("Other", "UTC");

            // WHEN
            final HttpResponse<String> changed = send("PUT", "/api/v1/sites/" + otherSite + "/funnels/" + id, owner,
                    SIGNUP_FUNNEL.replace("Signup", "Renamed"));
            final HttpResponse<String> deleted = send("DELETE", "/api/v1/sites/" + otherSite + "/funnels/" + id,
                    owner, null);
            final HttpResponse<String> read = send("GET", "/api/v1/sites/" + otherSite + "/stats/funnels/" + id,
                    owner, null);
            final HttpResponse<String> unknown = send("GET", "/api/v1/sites/" + site + "/stats/funnels/"
                    + UUID.randomUUID(), owner, null);

            // THEN
            assertThat(List.of(changed.statusCode(), deleted.statusCode(), read.statusCode(), unknown.statusCode()))
                    .as("status codes").containsExactly(404, 404, 404, 404);
            assertThat(json(unknown).get("code").asString()).as("code of an unknown funnel").isEqualTo("not_found");
            assertThat(names(json(send("GET", funnels(), owner, null)).get("data"))).as("the funnel, unchanged")
                    .containsExactly("Signup");
        }
    }

    /**
     * The visits at each step over events of {@link #first} in Europe/Berlin, one visit per visitor unless said:
     * <ul>
     * <li>visitor 1 (DE): 10:00 /, 10:01 /pricing, 10:02 signup: all three steps;</li>
     * <li>visitor 2: 10:00 /, 10:01 signup, 10:02 /pricing: two, the signup came before the pricing page;</li>
     * <li>visitor 3: 11:00 /pricing, 11:01 signup: none, without the first step;</li>
     * <li>visitor 4: 12:00 / and 12:40 /pricing, two visits 40 minutes apart: one step in the first, none in the
     * second;</li>
     * <li>visitor 5 (DE on / only): 13:00 /, 13:05 /prices: two;</li>
     * <li>visitor 6 on the next day, outside the range: 10:00 /, 10:01 /pricing, 10:02 signup.</li>
     * </ul>
     * Visits that reach the steps: 4, 3, 1.
     */
    @Nested
    class Steps {

        @BeforeEach
        void insertEvents() {
            event(1, first, "10:00", "pageview", "/", "DE");
            event(1, first, "10:01", "pageview", "/pricing", "DE");
            event(1, first, "10:02", "signup", "/pricing", "DE");
            event(2, first, "10:00", "pageview", "/", "");
            event(2, first, "10:01", "signup", "/", "");
            event(2, first, "10:02", "pageview", "/pricing", "");
            event(3, first, "11:00", "pageview", "/pricing", "");
            event(3, first, "11:01", "signup", "/pricing", "");
            event(4, first, "12:00", "pageview", "/", "");
            event(4, first, "12:40", "pageview", "/pricing", "");
            event(5, first, "13:00", "pageview", "/", "DE");
            event(5, first, "13:05", "pageview", "/prices", "");
            event(6, first.plusDays(1), "10:00", "pageview", "/", "");
            event(6, first.plusDays(1), "10:01", "pageview", "/pricing", "");
            event(6, first.plusDays(1), "10:02", "signup", "/pricing", "");
        }

        @Test
        void shouldCountTheVisitsThatReachEachStepInOrder() throws IOException, InterruptedException {
            // GIVEN
            final String id = json(create(owner, SIGNUP_FUNNEL)).get("id").asString();

            // WHEN
            final JsonNode result = result(id, "");

            // THEN
            assertThat(List.of(result.get("funnel_id").asString(), result.get("name").asString(),
                    result.get("range").get("from").asString(), result.get("range").get("to").asString()))
                    .as("funnel, name and range").containsExactly(id, "Signup", first.toString(), first.toString());
            assertThat(rows(result)).as("step visits conversion_rate drop_off drop_off_rate").containsExactly(
                    "pageview / null 4 1 0 null",
                    "pageview /pri* null 3 0.75 1 0.25",
                    "event null signup 1 0.25 2 0.667");
        }

        @Test
        void shouldRequireEveryEventThatCompletesAStepToMatchTheFilters() throws IOException, InterruptedException {
            // GIVEN
            final String id = json(create(owner, SIGNUP_FUNNEL)).get("id").asString();

            // WHEN
            final JsonNode result = result(id, "&filter=country:is:DE");

            // THEN: visitor 5's pricing page has no country
            assertThat(rows(result)).as("steps with the filter").containsExactly(
                    "pageview / null 2 1 0 null",
                    "pageview /pri* null 1 0.5 1 0.5",
                    "event null signup 1 0.5 0 0");
        }

        @Test
        void shouldNeedADifferentEventForARepeatedStep() throws IOException, InterruptedException {
            // GIVEN: visitor 7 views the home page twice
            event(7, first, "15:00", "pageview", "/", "");
            event(7, first, "15:01", "pageview", "/", "");
            final String id = json(create(owner, funnel("Twice home", step("pageview", "/"),
                    step("pageview", "/")))).get("id").asString();

            // WHEN
            final JsonNode result = result(id, "");

            // THEN
            assertThat(rows(result)).as("steps").containsExactly(
                    "pageview / null 5 1 0 null",
                    "pageview / null 1 0.2 4 0.8");
        }

        @Test
        void shouldMoveOnToALaterStepThatAlsoMatchesAnEarlierOne() throws IOException, InterruptedException {
            // GIVEN: every page matches the first step, /pricing also the second
            final String id = json(create(owner, funnel("Any page to pricing", step("pageview", "/*"),
                    step("pageview", "/pricing")))).get("id").asString();

            // WHEN
            final JsonNode result = result(id, "");

            // THEN: visitors 1 and 2 view / before /pricing; visitor 3's and 4's second visit start on /pricing
            assertThat(rows(result)).as("steps").containsExactly(
                    "pageview /* null 6 1 0 null",
                    "pageview /pricing null 2 0.333 4 0.667");
        }

        @Test
        void shouldOrderEventsWithTheSameTimestampByTheirId() throws IOException, InterruptedException {
            // GIVEN: visitor 8's click and pageview arrive in one request; the click's ID sorts first, visitor 9's last
            event(8, first, "16:00", "pageview", "/tie", "", "00000000-0000-7000-8000-00000000000b");
            event(8, first, "16:00", "click", "/tie", "", "00000000-0000-7000-8000-00000000000a");
            event(9, first, "16:00", "pageview", "/tie", "", "00000000-0000-7000-8000-00000000000c");
            event(9, first, "16:00", "click", "/tie", "", "00000000-0000-7000-8000-00000000000d");
            final String id = json(create(owner, funnel("Tie", step("pageview", "/tie"), step("event", "click"))))
                    .get("id").asString();

            // WHEN
            final JsonNode result = result(id, "");

            // THEN
            assertThat(rows(result)).as("steps").containsExactly(
                    "pageview /tie null 2 1 0 null",
                    "event null click 1 0.5 1 0.5");
        }

        @Test
        void shouldReportNoRatesWithoutVisits() throws IOException, InterruptedException {
            // GIVEN
            final String id = json(create(owner, SIGNUP_FUNNEL)).get("id").asString();

            // WHEN
            final JsonNode result = json(send("GET", "/api/v1/sites/" + site + "/stats/funnels/" + id
                    + "?range=custom&from=" + first.minusDays(10) + "&to=" + first.minusDays(9), owner, null));

            // THEN
            assertThat(rows(result)).as("a range without events").containsExactly(
                    "pageview / null 0 null 0 null",
                    "pageview /pri* null 0 null 0 null",
                    "event null signup 0 null 0 null");
        }

        private JsonNode result(final String id, final String query) throws IOException, InterruptedException {
            final HttpResponse<String> response = send("GET", "/api/v1/sites/" + site + "/stats/funnels/" + id
                    + "?range=custom&from=" + first + "&to=" + first + query, owner, null);
            assertThat(response.statusCode()).as("status code of the funnel (%s)", response.body()).isEqualTo(200);
            return json(response);
        }

        private List<String> rows(final JsonNode result) {
            final List<String> rows = new ArrayList<>();
            result.get("steps").forEach(step -> rows.add(step(step) + " " + step.get("visits").asLong() + " "
                    + rate(step.get("conversion_rate")) + " " + step.get("drop_off").asLong() + " "
                    + rate(step.get("drop_off_rate"))));
            return rows;
        }

        private static String rate(final JsonNode rate) {
            return rate.isNull() ? "null" : rate.decimalValue().stripTrailingZeros().toPlainString();
        }

        private void event(final long visitor, final LocalDate date, final String time, final String name,
                final String path, final String country) {
            event(visitor, date, time, name, path, country, UUID.randomUUID().toString());
        }

        private void event(final long visitor, final LocalDate date, final String time, final String name,
                final String path, final String country, final String eventId) {
            final String at = date.atTime(LocalTime.parse(time)).atZone(StatsDataset.BERLIN).toInstant().toString()
                    .replace("T", " ").replace("Z", "");
            new JdbcTemplate(clickHouse).update("""
                    INSERT INTO events (site_id, environment, local_date, timestamp, received_at, event_id, name,
                        visitor_id, hostname, pathname, country_code, validation_status, ingest_version)
                    VALUES (?, 'production', ?, ?, ?, ?, ?, ?, 'shop.example.com', ?, ?, 'unvalidated', 'test')
                    """, site, date.toString(), at, at, eventId, name, visitor, path, country);
        }
    }

    private String funnels() {
        return "/api/v1/sites/" + site + "/funnels";
    }

    private String newSite(final String name, final String timezone) throws IOException, InterruptedException {
        final HttpResponse<String> created = send("POST", "/api/v1/organizations/" + organization + "/sites", owner,
                JSON.writeValueAsString(Map.of("name", name, "timezone", timezone, "hostnames",
                        List.of("funnels-" + UUID.randomUUID().toString().substring(0, 8) + ".example.com"))));
        assertThat(created.statusCode()).as("status code of creating the site (%s)", created.body()).isEqualTo(201);
        return json(created).get("id").asString();
    }

    private HttpResponse<String> create(final String token, final String body)
            throws IOException, InterruptedException {
        return send("POST", funnels(), token, body);
    }

    private static String funnel(final String name, final String... steps) {
        return "{\"name\":" + JSON.writeValueAsString(name) + ",\"steps\":[" + String.join(",", steps) + "]}";
    }

    /** A step: a pageview of {@code target} as path, or an event of {@code target} as name. */
    private static String step(final String type, final String target) {
        return JSON.writeValueAsString(Map.of("type", type, "pageview".equals(type) ? "path" : "event_name", target));
    }

    private static String step(final JsonNode step) {
        return step.get("type").asString() + " " + text(step.get("path")) + " " + text(step.get("event_name"));
    }

    private static List<String> steps(final JsonNode funnel) {
        final List<String> steps = new ArrayList<>();
        funnel.get("steps").forEach(step -> steps.add(step(step)));
        return steps;
    }

    private static String text(final @Nullable JsonNode value) {
        return value == null || value.isNull() ? "null" : value.asString();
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
        jdbc.update("INSERT INTO memberships (organization_id, user_id, role) VALUES (?, ?, ?)", organization, user, role);
        return token;
    }

    private HttpResponse<String> send(final String method, final String path, final String token,
            final @Nullable String body) throws IOException, InterruptedException {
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

    private static List<String> pointers(final JsonNode errors) {
        final List<String> pointers = new ArrayList<>();
        errors.forEach(error -> pointers.add(error.get("pointer").asString()));
        return pointers;
    }

    private static List<String> names(final JsonNode funnels) {
        final List<String> names = new ArrayList<>();
        funnels.forEach(funnel -> names.add(funnel.get("name").asString()));
        return names;
    }
}
