package com.openmetrics.stats;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.ClickHouse;
import com.openmetrics.Jobs;
import com.openmetrics.identity.TestIdentityProvider;
import com.openmetrics.notifications.Notifications;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The alert rules of a site end to end (feature C8; contracts/openapi.yaml, Alerts tag): adding, listing and deleting
 * them with the roles of the organization, and the daily checks that notify every member once per rule and day. The
 * checked days are in 2028, after every day the rollups hold, so the numbers come from the raw events inserted here.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
        "spring.mail.host=localhost",
        "spring.mail.port=9",
        "openmetrics.alerts.check-interval=1h"})
class AlertRulesIntegrationTests extends AbstractIntegrationTest {

    private static final TestIdentityProvider IDP = new TestIdentityProvider();

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** The day the checks look at: a Tuesday. */
    private static final LocalDate DAY = LocalDate.parse("2028-03-14");

    /** 07:00 in Berlin on the day after {@link #DAY}. */
    private static final Instant MORNING = Instant.parse("2028-03-15T06:00:00Z");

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
    private DataSource clickHouse;

    @Autowired
    private AlertRuleRepository rules;

    @Autowired
    private StatsRepository stats;

    @Autowired
    private GoalRepository goals;

    @Autowired
    private Notifications notifications;

    @Autowired
    private Jobs jobs;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private String owner;

    private UUID organization;

    private String site;

    private String suffix;

    @BeforeEach
    void signUpOwnerWithASite() throws IOException, InterruptedException {
        suffix = UUID.randomUUID().toString().substring(0, 8);
        owner = signedUp("Ada Lovelace");
        organization = UUID.fromString(json(send("GET", "/api/v1/organizations", owner, null))
                .get("data").get(0).get("id").asString());
        final HttpResponse<String> created = send("POST", "/api/v1/organizations/" + organization + "/sites", owner,
                JSON.writeValueAsString(Map.of("name", "Shop", "timezone", "Europe/Berlin", "hostnames",
                        List.of("alerts-" + suffix + ".example.com"))));
        assertThat(created.statusCode()).as("status code of creating the site (%s)", created.body()).isEqualTo(201);
        site = json(created).get("id").asString();
    }

    @AfterEach
    void deleteUsersAndTheirData() {
        new JdbcTemplate(clickHouse).update("DELETE FROM events WHERE site_id = ?", site);
        jdbc.update("""
                DELETE FROM jobs WHERE type = 'email'
                  AND lower(payload->>'to') IN (SELECT lower(email) FROM users WHERE idp_issuer = ?)
                """, TestIdentityProvider.ISSUER);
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
        void shouldLetEditorsAddAndDeleteRulesAndEveryMemberListThem() throws Exception {
            // GIVEN a viewer and an editor
            final String viewer = member("viewer");
            final String editor = member("editor");

            // WHEN the editor adds a rule
            final HttpResponse<String> created = create(editor, Map.of("type", "traffic_drop", "metric", "visitors",
                    "threshold", 50));

            // THEN
            assertThat(created.statusCode()).as("status code (%s)", created.body()).isEqualTo(201);
            final JsonNode rule = json(created);
            assertThat(rule.get("type").asString()).isEqualTo("traffic_drop");
            assertThat(rule.get("metric").asString()).isEqualTo("visitors");
            assertThat(rule.get("goal_id").isNull()).as("no goal").isTrue();
            assertThat(rule.get("threshold").asInt()).isEqualTo(50);
            final HttpResponse<String> listed = send("GET", rules(), viewer, null);
            assertThat(listed.statusCode()).isEqualTo(200);
            assertThat(json(listed).get("data")).extracting(node -> node.get("id").asString())
                    .containsExactly(rule.get("id").asString());

            // AND the viewer may not add or delete
            assertThat(create(viewer, Map.of("type", "traffic_drop", "metric", "visitors", "threshold", 50))
                    .statusCode()).as("viewer adds").isEqualTo(403);
            assertThat(send("DELETE", rules() + "/" + rule.get("id").asString(), viewer, null).statusCode())
                    .as("viewer deletes").isEqualTo(403);

            // WHEN the editor deletes it, twice
            assertThat(send("DELETE", rules() + "/" + rule.get("id").asString(), editor, null).statusCode())
                    .isEqualTo(204);
            assertThat(send("DELETE", rules() + "/" + rule.get("id").asString(), editor, null).statusCode())
                    .as("again").isEqualTo(404);
            assertThat(jdbc.queryForList("SELECT action FROM audit_log WHERE organization_id = ? AND action LIKE "
                    + "'alert_rule.%' ORDER BY id", String.class, organization))
                    .containsExactly("alert_rule.created", "alert_rule.deleted");
        }

        @Test
        void shouldRefuseRulesThatDoNotFitTheirType() throws Exception {
            final String goal = goal("Signup", "signup");
            final List<Map<String, Object>> invalid = List.of(
                    Map.of("type", "traffic_spike", "threshold", 50),
                    Map.of("type", "traffic_spike", "metric", "visitors", "goal_id", goal, "threshold", 50),
                    Map.of("type", "traffic_spike", "metric", "visitors", "threshold", 1001),
                    Map.of("type", "traffic_drop", "metric", "pageviews", "threshold", 101),
                    Map.of("type", "goal_below", "threshold", 5),
                    Map.of("type", "goal_below", "goal_id", goal, "metric", "visitors", "threshold", 5),
                    Map.of("type", "goal_below", "goal_id", UUID.randomUUID().toString(), "threshold", 5),
                    Map.of("type", "goal_below", "goal_id", goal, "threshold", 0));
            for (final Map<String, Object> rule : invalid) {
                final HttpResponse<String> response = create(owner, rule);
                assertThat(response.statusCode()).as("status code of %s (%s)", rule, response.body())
                        .isEqualTo(422);
            }
            assertThat(create(owner, Map.of("type", "traffic_spike", "metric", "pageviews", "threshold", 1000))
                    .statusCode()).as("the largest spike").isEqualTo(201);
            assertThat(create(owner, Map.of("type", "goal_below", "goal_id", goal, "threshold", 1000000))
                    .statusCode()).as("the largest goal threshold").isEqualTo(201);
        }

        @Test
        void shouldAllowTwentyRulesASite() throws Exception {
            for (int i = 1; i <= AlertRules.MAX_RULES; i++) {
                assertThat(create(owner, Map.of("type", "traffic_spike", "metric", "visitors", "threshold", i))
                        .statusCode()).as("rule %d", i).isEqualTo(201);
            }
            assertThat(create(owner, Map.of("type", "traffic_spike", "metric", "visitors", "threshold", 99))
                    .statusCode()).as("one more").isEqualTo(409);
        }
    }

    @Nested
    class Checking {

        @Test
        void shouldNotifyEveryMemberOnceWhenTrafficDrops() throws Exception {
            // GIVEN 20 visitors a day in the week before the day, and 5 on the day
            final String viewer = member("viewer");
            baseline(20);
            visitors(DAY, 5, 1000);
            create(owner, Map.of("type", "traffic_drop", "metric", "visitors", "threshold", 50));
            create(owner, Map.of("type", "traffic_spike", "metric", "visitors", "threshold", 50));

            // WHEN the checks run the next morning, and again an hour later
            final int fired = checks(MORNING).checkDue();
            final int again = checks(MORNING.plusSeconds(3600)).checkDue();

            // THEN the drop fired once, for every member, and both rules are checked for the day
            assertThat(fired).as("fired").isEqualTo(1);
            assertThat(again).as("fired again").isZero();
            for (final String token : List.of(owner, viewer)) {
                final JsonNode list = json(send("GET", "/api/v1/me/notifications", token, null)).get("data");
                assertThat(list).as("notifications").hasSize(1);
                assertThat(list.get(0).get("kind").asString()).isEqualTo("alert_traffic");
                assertThat(list.get(0).get("title").asString()).isEqualTo("Shop: visitors down 75% on 14 March 2028");
                assertThat(list.get(0).get("body").asString()).isEqualTo("Shop had 5 visitors on 14 March 2028, "
                        + "against a daily mean of 20 in the seven days before. The rule fires at 50% below the mean.");
                assertThat(list.get(0).get("link").asString()).isEqualTo("/?site=" + site);
            }
            assertThat(jdbc.queryForList("SELECT DISTINCT last_checked_on::text FROM alert_rules WHERE site_id = ?::uuid",
                    String.class, site)).containsExactly(DAY.toString());
        }

        @Test
        void shouldNotifyWhenPageviewsSpike() throws Exception {
            // GIVEN 20 visitors a day, one pageview each, and on the day 10 visitors with 5 pageviews each
            baseline(20);
            for (int page = 0; page < 5; page++) {
                visitors(DAY, 10, 1000);
            }
            create(owner, Map.of("type", "traffic_spike", "metric", "pageviews", "threshold", 100));
            create(owner, Map.of("type", "traffic_spike", "metric", "visitors", "threshold", 10));

            // WHEN
            final int fired = checks(MORNING).checkDue();

            // THEN only the pageviews rose: 50 against 20
            assertThat(fired).isEqualTo(1);
            assertThat(titles()).containsExactly("Shop: pageviews up 150% on 14 March 2028");
        }

        @Test
        void shouldNotCompareWithAQuietWeek() throws Exception {
            // GIVEN 9 visitors a day, and none on the day
            baseline(9);
            create(owner, Map.of("type", "traffic_drop", "metric", "visitors", "threshold", 50));

            // WHEN
            final int fired = checks(MORNING).checkDue();

            // THEN
            assertThat(fired).isZero();
            assertThat(jdbc.queryForObject("SELECT last_checked_on::text FROM alert_rules WHERE site_id = ?::uuid",
                    String.class, site)).as("checked anyway").isEqualTo(DAY.toString());
        }

        @Test
        void shouldNotifyWhenAGoalHasFewerConversionsThanTheThreshold() throws Exception {
            // GIVEN 2 signups on the day, and goals of at least 3 and at least 2
            final String goal = goal("Signup", "signup");
            for (int visitor = 0; visitor < 2; visitor++) {
                event(DAY, 500 + visitor, "signup");
            }
            create(owner, Map.of("type", "goal_below", "goal_id", goal, "threshold", 3));
            create(owner, Map.of("type", "goal_below", "goal_id", goal, "threshold", 2));

            // WHEN
            final int fired = checks(MORNING).checkDue();

            // THEN
            assertThat(fired).isEqualTo(1);
            final JsonNode sent = json(send("GET", "/api/v1/me/notifications", owner, null)).get("data").get(0);
            assertThat(sent.get("kind").asString()).isEqualTo("alert_goal");
            assertThat(sent.get("title").asString()).isEqualTo("Shop: Signup below 3 on 14 March 2028");
            assertThat(sent.get("body").asString()).isEqualTo(
                    "The goal Signup of Shop had 2 conversions on 14 March 2028, fewer than the 3 of its alert rule.");
        }

        @Test
        void shouldWaitUntilSixInTheMorningInTheSitesTimezone() throws Exception {
            // GIVEN a rule that would fire
            baseline(20);
            create(owner, Map.of("type", "traffic_drop", "metric", "visitors", "threshold", 50));

            // WHEN the checks run at 05:59 in Berlin
            final int early = checks(Instant.parse("2028-03-15T04:59:00Z")).checkDue();

            // THEN nothing is checked yet; at 06:00 it is
            assertThat(early).as("at 05:59").isZero();
            assertThat(jdbc.queryForObject("SELECT last_checked_on FROM alert_rules WHERE site_id = ?::uuid",
                    LocalDate.class, site)).as("not checked").isNull();
            assertThat(checks(Instant.parse("2028-03-15T05:00:00Z")).checkDue()).as("at 06:00").isEqualTo(1);
        }

        private List<String> titles() throws IOException, InterruptedException {
            final List<String> titles = new ArrayList<>();
            json(send("GET", "/api/v1/me/notifications", owner, null)).get("data")
                    .forEach(node -> titles.add(node.get("title").asString()));
            return titles;
        }

        private AlertChecks checks(final Instant now) {
            return new AlertChecks(rules, stats, goals, notifications, jobs, transactionManager,
                    Clock.fixed(now, ZoneOffset.UTC));
        }

        /** The given visitors on each of the seven days before {@link #DAY}, one pageview each. */
        private void baseline(final int perDay) {
            for (int days = 1; days <= AlertChecks.BASELINE_DAYS; days++) {
                visitors(DAY.minusDays(days), perDay, days * 100L);
            }
        }

        private void visitors(final LocalDate date, final int count, final long first) {
            for (int visitor = 0; visitor < count; visitor++) {
                event(date, first + visitor, "pageview");
            }
        }

        private void event(final LocalDate date, final long visitor, final String name) {
            StatsDataset.insert(new JdbcTemplate(clickHouse), UUID.fromString(site), "production", visitor, date,
                    LocalTime.NOON.toString(), name, "/", "", "", "DE", "desktop", "Firefox", "Linux", false,
                    UUID.randomUUID());
        }
    }

    private String goal(final String name, final String eventName) throws IOException, InterruptedException {
        final HttpResponse<String> created = send("POST", "/api/v1/sites/" + site + "/goals", owner,
                JSON.writeValueAsString(Map.of("name", name, "type", "event", "event_name", eventName)));
        assertThat(created.statusCode()).as("status code of creating the goal (%s)", created.body()).isEqualTo(201);
        return json(created).get("id").asString();
    }

    private HttpResponse<String> create(final String token, final Map<String, Object> rule)
            throws IOException, InterruptedException {
        return send("POST", rules(), token, JSON.writeValueAsString(new HashMap<>(rule)));
    }

    private String rules() {
        return "/api/v1/sites/" + site + "/alert-rules";
    }

    /** Signs up another user and makes them a member of {@link #organization} with the role. */
    private String member(final String role) throws IOException, InterruptedException {
        final String token = signedUp("Grace Hopper");
        final UUID user = UUID.fromString(json(send("GET", "/api/v1/me", token, null)).get("id").asString());
        jdbc.update("INSERT INTO memberships (organization_id, user_id, role) VALUES (?, ?, ?)", organization, user,
                role);
        return token;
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
}
