package com.openmetrics.stats;

import static com.openmetrics.ValidationFailedAssertions.assertValidationFailed;
import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.ClickHouse;
import com.openmetrics.identity.TestIdentityProvider;
import com.openmetrics.sites.SiteAccess.ReadableSite;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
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
 * Goals end to end (contracts/openapi.yaml, Goals tag, and {@code stats/conversions}): creating, listing, changing
 * and deleting them with the roles of the organization, and their conversions over the events of
 * {@link StatsDataset}. That other organizations cannot reach them is checked by
 * {@code TenantIsolationIntegrationTests}.
 *
 * <p>Requests commit in the server's threads, so the users of the test provider, everything they created and the
 * site's events are deleted after each test.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class GoalsIntegrationTests extends AbstractIntegrationTest {

    private static final TestIdentityProvider IDP = new TestIdentityProvider();

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @DynamicPropertySource
    static void identityProvider(final DynamicPropertyRegistry registry) {
        registry.add("openmetrics.identity.issuer", () -> TestIdentityProvider.ISSUER);
        registry.add("openmetrics.identity.audience", () -> TestIdentityProvider.AUDIENCE);
        registry.add("openmetrics.identity.jwk-set-uri", () -> IDP.url() + "/jwks");
        registry.add("openmetrics.identity.userinfo-uri", () -> IDP.url() + "/userinfo");
    }

    /** Within the retention period; old enough for the rollups to have nothing to do with it. */
    private final LocalDate first = LocalDate.now(StatsDataset.BERLIN).minusDays(100);

    private final LocalDate second = first.plusDays(1);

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
        final HttpResponse<String> created = send("POST", "/api/v1/organizations/" + organization + "/sites", owner,
                JSON.writeValueAsString(Map.of("name", "Shop", "timezone", "Europe/Berlin",
                        "hostnames", List.of("goals-" + UUID.randomUUID().toString().substring(0, 8) + ".example.com"))));
        assertThat(created.statusCode()).as("status code of creating the site (%s)", created.body()).isEqualTo(201);
        site = json(created).get("id").asString();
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
        void shouldCreateGoalsAndListThemSortedByName() throws IOException, InterruptedException {
            // GIVEN
            create(owner, goal("signup", "event", null, "signup", null));

            // WHEN
            final HttpResponse<String> created = create(owner, goal("  Saw pricing ", "pageview", "/pricing*", null,
                    "visitors"));

            // THEN
            assertThat(created.statusCode()).as("status code (%s)", created.body()).isEqualTo(201);
            final JsonNode goal = json(created);
            assertThat(List.of(goal.get("name").asString(), goal.get("type").asString(), goal.get("path").asString(),
                    String.valueOf(goal.get("event_name").isNull()), goal.get("count_by").asString()))
                    .as("name trimmed, type, path, no event name, count by")
                    .containsExactly("Saw pricing", "pageview", "/pricing*", "true", "visitors");
            assertThat(goal.get("created_at").asString()).as("created at").isNotBlank();
            final JsonNode list = json(send("GET", goals(), owner, null)).get("data");
            assertThat(names(list)).as("goals, sorted by name regardless of case")
                    .containsExactly("Saw pricing", "signup");
            assertThat(list.get(1).get("count_by").asString()).as("count by, by default").isEqualTo("visits");
            assertThat(list.get(1).get("path").isNull()).as("no path for an event goal").isTrue();
        }

        @Test
        void shouldChangeAGoalAndRecordEveryChangeInTheAuditLog() throws IOException, InterruptedException {
            // GIVEN
            final String id = json(create(owner, goal("Signup", "event", null, "signup", null))).get("id").asString();

            // WHEN
            final HttpResponse<String> changed = send("PUT", goals() + "/" + id, owner,
                    goal("Purchases", "revenue", null, "purchase", "visitors"));
            final HttpResponse<String> deleted = send("DELETE", goals() + "/" + id, owner, null);

            // THEN
            assertThat(changed.statusCode()).as("status code of the change (%s)", changed.body()).isEqualTo(200);
            assertThat(List.of(json(changed).get("id").asString(), json(changed).get("name").asString(),
                    json(changed).get("type").asString(), json(changed).get("event_name").asString(),
                    json(changed).get("count_by").asString()))
                    .as("the changed goal").containsExactly(id, "Purchases", "revenue", "purchase", "visitors");
            assertThat(deleted.statusCode()).as("status code of the deletion").isEqualTo(204);
            assertThat(json(send("GET", goals(), owner, null)).get("data").size()).as("goals left").isZero();
            assertThat(jdbc.queryForList("""
                    SELECT action || ' ' || (details ->> 'goal_id') FROM audit_log
                    WHERE organization_id = ? AND target_id = ? ORDER BY occurred_at, id
                    """, String.class, organization, UUID.fromString(site)))
                    .as("audit records of the site")
                    .contains("goal.created " + id, "goal.updated " + id, "goal.deleted " + id);
        }

        @Test
        void shouldLetViewersListButNotChangeGoals() throws IOException, InterruptedException {
            // GIVEN
            final String id = json(create(owner, goal("Signup", "event", null, "signup", null))).get("id").asString();
            final String viewer = member("viewer");
            final String admin = member("admin");

            // WHEN
            final HttpResponse<String> listed = send("GET", goals(), viewer, null);
            final HttpResponse<String> created = create(viewer, goal("Viewer's", "event", null, "viewed", null));
            final HttpResponse<String> changed = send("PUT", goals() + "/" + id, viewer,
                    goal("Renamed", "event", null, "signup", null));
            final HttpResponse<String> deleted = send("DELETE", goals() + "/" + id, viewer, null);
            final HttpResponse<String> byAdmin = send("PUT", goals() + "/" + id, admin,
                    goal("Renamed", "event", null, "signup", null));

            // THEN
            assertThat(listed.statusCode()).as("status code of the viewer's list").isEqualTo(200);
            assertThat(names(json(listed).get("data"))).as("goals the viewer sees").containsExactly("Signup");
            assertThat(List.of(created.statusCode(), changed.statusCode(), deleted.statusCode()))
                    .as("status codes of the viewer's creation, change and deletion").containsExactly(403, 403, 403);
            assertThat(json(created).get("code").asString()).as("code").isEqualTo("forbidden");
            assertThat(byAdmin.statusCode()).as("status code of the admin's change (%s)", byAdmin.body())
                    .isEqualTo(200);
        }

        @Test
        void shouldRefuseANameTheSiteAlreadyHasInAnotherCase() throws IOException, InterruptedException {
            // GIVEN
            create(owner, goal("Signup", "event", null, "signup", null));
            final String other = json(create(owner, goal("Pricing", "pageview", "/pricing", null, null)))
                    .get("id").asString();

            // WHEN
            final HttpResponse<String> created = create(owner, goal("SIGNUP", "event", null, "register", null));
            final HttpResponse<String> renamed = send("PUT", goals() + "/" + other, owner,
                    goal("signup", "pageview", "/pricing", null, null));

            // THEN
            assertThat(List.of(created.statusCode(), renamed.statusCode())).as("status codes")
                    .containsExactly(409, 409);
            assertThat(json(created).get("code").asString()).as("code").isEqualTo("conflict");
        }

        @Test
        void shouldRefuseTheTwentyFirstGoal() throws IOException, InterruptedException {
            // GIVEN
            for (final int index : IntStream.range(0, Goals.MAX_GOALS).toArray()) {
                assertThat(create(owner, goal("Goal " + index, "event", null, "event_" + index, null)).statusCode())
                        .as("status code of goal %d", index).isEqualTo(201);
            }

            // WHEN
            final HttpResponse<String> response = create(owner, goal("One more", "event", null, "more", null));

            // THEN
            assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(409);
        }

        @ParameterizedTest(name = "{0}")
        @CsvSource(nullValues = "null", textBlock = """
                a pageview goal without a path,          '"name":"G","type":"pageview"',                                       /path
                a pageview goal with an event name,      '"name":"G","type":"pageview","path":"/a","event_name":"signup"',     /event_name
                an event goal without an event name,     '"name":"G","type":"event"',                                          /event_name
                an event goal with a path,               '"name":"G","type":"event","event_name":"signup","path":"/a"',        /path
                a revenue goal without an event name,    '"name":"G","type":"revenue"',                                        /event_name
                the pageview event,                      '"name":"G","type":"event","event_name":"pageview"',                  /event_name
                a path without a slash,                  '"name":"G","type":"pageview","path":"pricing"',                      /path
                a path with a space,                     '"name":"G","type":"pageview","path":"/a b"',                         /path
                a name of spaces,                        '"name":"   ","type":"event","event_name":"signup"',                  /name
                an event name with a space,              '"name":"G","type":"event","event_name":"sign up"',                   /event_name
                """)
        void shouldRefuseAnInvalidGoal(final String label, final String members, final String pointer)
                throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> response = create(owner, "{" + members + "}");

            // THEN
            assertThat(response.statusCode()).as("status code of %s (%s)", label, response.body()).isEqualTo(422);
            assertThat(pointers(assertValidationFailed(response.body()))).as("pointers of %s", label)
                    .containsExactly(pointer);
        }

        @Test
        void shouldAnswerNotFoundForAGoalOfAnotherSite() throws IOException, InterruptedException {
            // GIVEN
            final String id = json(create(owner, goal("Signup", "event", null, "signup", null))).get("id").asString();
            final String otherSite = json(send("POST", "/api/v1/organizations/" + organization + "/sites", owner,
                    JSON.writeValueAsString(Map.of("name", "Other", "timezone", "UTC",
                            "hostnames", List.of("other-" + UUID.randomUUID().toString().substring(0, 8)
                                    + ".example.com"))))).get("id").asString();

            // WHEN
            final HttpResponse<String> changed = send("PUT", "/api/v1/sites/" + otherSite + "/goals/" + id, owner,
                    goal("Renamed", "event", null, "signup", null));
            final HttpResponse<String> deleted = send("DELETE", "/api/v1/sites/" + otherSite + "/goals/" + id, owner,
                    null);

            // THEN
            assertThat(List.of(changed.statusCode(), deleted.statusCode())).as("status codes")
                    .containsExactly(404, 404);
            assertThat(names(json(send("GET", goals(), owner, null)).get("data"))).as("the goal, unchanged")
                    .containsExactly("Signup");
        }
    }

    /**
     * Conversions over {@link StatsDataset} and two purchases on the second day. Visits: on the first day visitor 1
     * has two (20:30 on /pricing and 23:30 on /, three hours apart); on the second visitor 1 has one (09:10 on /),
     * visitor 2 two (09:50 on /pricing and 14:00 a signup without a pageview), and visitors 7 and 8 one purchase
     * each, 7's with revenue: 7 visits. Visitors per day: 1 on the first, 4 on the second: 5.
     */
    @Nested
    class Conversions {

        @BeforeEach
        void insertEvents() {
            final ReadableSite readable = new ReadableSite(organization, UUID.fromString(site), "Europe/Berlin", "EUR");
            StatsDataset.insert(clickHouse, readable, first, second);
            purchase(7, "12:00", "19.90");
            purchase(8, "12:30", null);
        }

        @Test
        void shouldCountEachGoalPerVisitOrPerVisitor() throws IOException, InterruptedException {
            // GIVEN
            create(owner, goal("Pricing visits", "pageview", "/pricing", null, null));
            create(owner, goal("Pricing visitors", "pageview", "/pricing", null, "visitors"));
            create(owner, goal("Signup", "event", null, "signup", null));
            create(owner, goal("Purchase", "event", null, "purchase", null));
            create(owner, goal("Revenue", "revenue", null, "purchase", "visitors"));
            create(owner, goal("Revenue visits", "revenue", null, "purchase", null));
            create(owner, goal("Any page", "pageview", "/*", null, null));

            // WHEN
            final JsonNode conversions = conversions("");

            // THEN
            assertThat(conversions.get("range").get("from").asString()).as("range from").isEqualTo(first.toString());
            assertThat(rows(conversions)).as("goal type count_by conversions/total rate").containsExactly(
                    "Any page pageview visits 4/7 0.571",
                    "Pricing visitors pageview visitors 2/5 0.4",
                    "Pricing visits pageview visits 2/7 0.286",
                    "Purchase event visits 2/7 0.286",
                    "Revenue revenue visitors 1/5 0.2",
                    "Revenue visits revenue visits 1/7 0.143",
                    "Signup event visits 1/7 0.143");
        }

        @ParameterizedTest(name = "{0} matches {1} visits")
        @CsvSource(textBlock = """
                /pricing,  2
                /PRICING,  0
                /pri_ing,  0
                /pri%ing,  0
                /pri*,     2
                *,         0
                /,         2
                /*ing,     2
                """)
        void shouldMatchThePathExactlyWithAStarForAnyCharacters(final String path, final long visits)
                throws IOException, InterruptedException {
            // GIVEN
            assertThat(create(owner, goal("Page", "pageview", path, null, null)).statusCode())
                    .as("status code of creating the goal for %s", path).isIn(201, 422);

            // WHEN
            final JsonNode goals = conversions("").get("goals");

            // THEN: a path that does not start with / is refused, and so matches nothing
            assertThat(goals.isEmpty() ? 0 : goals.get(0).get("conversions").asLong()).as("conversions of %s", path)
                    .isEqualTo(visits);
        }

        @Test
        void shouldNarrowConversionsAndTotalWithTheFilters() throws IOException, InterruptedException {
            // GIVEN: DE events are visitor 1's, in three visits; the /pricing pageview of the first day is one of them
            create(owner, goal("Pricing", "pageview", "/pricing", null, null));
            create(owner, goal("Signup", "event", null, "signup", "visitors"));

            // WHEN
            final JsonNode conversions = conversions("&filter=country:is:DE");

            // THEN: visitor 2's /pricing pageview and signup have no country
            assertThat(rows(conversions)).as("conversions with the filter").containsExactly(
                    "Pricing pageview visits 1/3 0.333",
                    "Signup event visitors 0/2 0");
        }

        @Test
        void shouldCompareEachGoalWithTheComparisonRange() throws IOException, InterruptedException {
            // GIVEN: the second day against the first; /pricing is visited once on each, in 5 and 2 visits
            create(owner, goal("Pricing", "pageview", "/pricing", null, null));

            // WHEN
            final HttpResponse<String> response = send("GET", "/api/v1/sites/" + site + "/stats/conversions"
                    + "?range=custom&from=" + second + "&to=" + second + "&compare=custom&compare_from=" + first
                    + "&compare_to=" + first, owner, null);
            final JsonNode plain = json(send("GET", "/api/v1/sites/" + site + "/stats/conversions?range=custom&from="
                    + second + "&to=" + second, owner, null));

            // THEN
            assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
            final JsonNode conversions = json(response);
            assertThat(rows(conversions)).as("the range").containsExactly("Pricing pageview visits 1/5 0.2");
            final JsonNode comparison = conversions.get("comparison");
            assertThat(comparison.get("range").get("from").asString()).as("comparison range")
                    .isEqualTo(first.toString());
            final JsonNode compared = comparison.get("goals").get(0);
            assertThat(compared.get("goal_id").asString()).as("same goal")
                    .isEqualTo(conversions.get("goals").get(0).get("goal_id").asString());
            assertThat(List.of(compared.get("conversions").asLong(), compared.get("total").asLong()))
                    .as("conversions/total of the first day").containsExactly(1L, 2L);
            assertThat(compared.get("conversion_rate").decimalValue()).isEqualByComparingTo("0.5");
            assertThat(plain.has("comparison")).as("no comparison without compare").isFalse();
        }

        @Test
        void shouldReportNoRateWithoutVisitsAndNoGoalsForASiteWithout() throws IOException, InterruptedException {
            // GIVEN
            final JsonNode none = conversions("");
            create(owner, goal("Signup", "event", null, "signup", null));

            // WHEN
            final JsonNode empty = json(send("GET", "/api/v1/sites/" + site + "/stats/conversions?range=custom&from="
                    + first.minusDays(10) + "&to=" + first.minusDays(9), owner, null));

            // THEN
            assertThat(none.get("goals").size()).as("goals of a site without any").isZero();
            assertThat(rows(empty)).as("a range without events").containsExactly("Signup event visits 0/0 null");
        }

        @Test
        void shouldGiveTheRevenueOfRevenueGoalsInTheReportingCurrency() throws IOException, InterruptedException {
            // GIVEN a revenue goal of purchases, and an event goal of the same purchases
            create(owner, goal("Revenue", "revenue", null, "purchase", "visitors"));
            create(owner, goal("Purchase", "event", null, "purchase", "visitors"));

            // WHEN
            final JsonNode conversions = conversions("&compare=previous_period");

            // THEN the revenue goal has the one purchase with revenue; the event goal has none
            assertThat(conversions.get("reporting_currency").asString()).isEqualTo("EUR");
            final JsonNode goals = conversions.get("goals");
            assertThat(goals.get(0).get("name").asString()).isEqualTo("Purchase");
            assertThat(goals.get(0).get("revenue").isNull()).as("an event goal has no revenue").isTrue();
            assertThat(goals.get(1).get("name").asString()).isEqualTo("Revenue");
            assertThat(goals.get(1).get("revenue").asString()).as("the revenue goal's revenue").isEqualTo("19.90");
            assertThat(conversions.get("comparison").get("goals").get(1).get("revenue").asString())
                    .as("the revenue goal in the comparison range, without purchases").isEqualTo("0.00");
        }

        private JsonNode conversions(final String query) throws IOException, InterruptedException {
            final HttpResponse<String> response = send("GET", "/api/v1/sites/" + site
                    + "/stats/conversions?range=custom&from=" + first + "&to=" + second + query, owner, null);
            assertThat(response.statusCode()).as("status code of the conversions (%s)", response.body())
                    .isEqualTo(200);
            return json(response);
        }

        private List<String> rows(final JsonNode conversions) {
            final List<String> rows = new ArrayList<>();
            conversions.get("goals").forEach(goal -> rows.add(goal.get("name").asString() + " "
                    + goal.get("type").asString() + " " + goal.get("count_by").asString() + " "
                    + goal.get("conversions").asLong() + "/" + goal.get("total").asLong() + " "
                    + (goal.get("conversion_rate").isNull() ? "null"
                            : goal.get("conversion_rate").decimalValue().stripTrailingZeros().toPlainString())));
            return rows;
        }

        private void purchase(final long visitor, final String time, final @Nullable String revenue) {
            final String at = second.atTime(LocalTime.parse(time)).atZone(StatsDataset.BERLIN).toInstant().toString()
                    .replace("T", " ").replace("Z", "");
            new JdbcTemplate(clickHouse).update("""
                    INSERT INTO events (site_id, environment, local_date, timestamp, received_at, event_id, name,
                        visitor_id, hostname, pathname, revenue_amount, revenue_currency, validation_status,
                        ingest_version)
                    VALUES (?, 'production', ?, ?, ?, ?, 'purchase', ?, 'shop.example.com', '/checkout', ?, ?,
                        'unvalidated', 'test')
                    """, site, second.toString(), at, at, UUID.randomUUID().toString(), visitor, revenue,
                    revenue == null ? "" : "EUR");
        }
    }

    private String goals() {
        return "/api/v1/sites/" + site + "/goals";
    }

    private HttpResponse<String> create(final String token, final String body)
            throws IOException, InterruptedException {
        return send("POST", goals(), token, body);
    }

    private static String goal(final String name, final String type, final @Nullable String path,
            final @Nullable String eventName, final @Nullable String countBy) {
        final Map<String, String> goal = new HashMap<>(Map.of("name", name, "type", type));
        if (path != null) {
            goal.put("path", path);
        }
        if (eventName != null) {
            goal.put("event_name", eventName);
        }
        if (countBy != null) {
            goal.put("count_by", countBy);
        }
        return JSON.writeValueAsString(goal);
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

    private static List<String> names(final JsonNode goals) {
        final List<String> names = new ArrayList<>();
        goals.forEach(goal -> names.add(goal.get("name").asString()));
        return names;
    }
}
