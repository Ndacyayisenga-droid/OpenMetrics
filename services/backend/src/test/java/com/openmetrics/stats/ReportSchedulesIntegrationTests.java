package com.openmetrics.stats;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.ClickHouse;
import com.openmetrics.Jobs;
import com.openmetrics.SchedulePeriods;
import com.openmetrics.identity.TestIdentityProvider;
import com.openmetrics.mail.Language;
import com.openmetrics.mail.Mailer;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.LinkedHashMap;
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
 * Scheduled email reports end to end (feature A18; contracts/openapi.yaml, report schedules of the Reports tag and the
 * Report emails tag): scheduling with the roles of the organization, recipients who are members or must confirm, the
 * public links of the emails, and the runs that send a period's numbers once, also across daylight-saving changes.
 * Emails are checked as the {@code email} jobs the Mail module queues: their template and variables, which it
 * renders before queueing. That other organizations cannot reach the schedules is checked by
 * {@code TenantIsolationIntegrationTests}.
 *
 * <p>Requests commit in the server's threads, so the users of the test provider, everything they created, the site's
 * events and the queued emails are deleted after each test.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
        // An SMTP server, so emails are queued; nothing listens there, and no test waits for a delivery.
        "spring.mail.host=localhost",
        "spring.mail.port=9",
        "openmetrics.reports.app-url=https://app.example.com/",
        "openmetrics.reports.schedule-interval=1h"})
class ReportSchedulesIntegrationTests extends AbstractIntegrationTest {

    private static final TestIdentityProvider IDP = new TestIdentityProvider();

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** The domain of the addresses that are not members. */
    private static final String OUTSIDE = "@partner.example.org";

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

    @Autowired
    private ReportScheduleRepository repository;

    @Autowired
    private ReportDigest digest;

    @Autowired
    private Mailer mailer;

    @Autowired
    private Jobs jobs;

    @Autowired
    private ReportScheduleProperties properties;

    @Autowired
    private PlatformTransactionManager transactionManager;

    /** The owner of {@link #organization}. */
    private String owner;

    private String ownerEmail;

    private UUID organization;

    /** A site of {@link #organization}, in Europe/Berlin. */
    private String site;

    /** Makes the addresses of this test unique, so emails queued by other tests never count. */
    private String suffix;

    @BeforeEach
    void signUpOwnerWithASite() throws IOException, InterruptedException {
        suffix = UUID.randomUUID().toString().substring(0, 8);
        owner = signedUp("Ada Lovelace");
        ownerEmail = json(send("GET", "/api/v1/me", owner, null)).get("email").asString();
        organization = UUID.fromString(json(send("GET", "/api/v1/organizations", owner, null))
                .get("data").get(0).get("id").asString());
        final HttpResponse<String> created = send("POST", "/api/v1/organizations/" + organization + "/sites", owner,
                JSON.writeValueAsString(Map.of("name", "Shop", "timezone", "Europe/Berlin", "hostnames",
                        List.of("schedules-" + suffix + ".example.com"))));
        assertThat(created.statusCode()).as("status code of creating the site (%s)", created.body()).isEqualTo(201);
        site = json(created).get("id").asString();
    }

    @AfterEach
    void deleteUsersAndTheirData() {
        new JdbcTemplate(clickHouse).update("DELETE FROM events WHERE site_id = ?", site);
        jdbc.update("""
                DELETE FROM jobs WHERE type = 'email'
                  AND (payload->>'to' LIKE ?
                       OR lower(payload->>'to') IN (SELECT lower(email) FROM users WHERE idp_issuer = ?))
                """, "%-" + suffix + OUTSIDE, TestIdentityProvider.ISSUER);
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
        void shouldScheduleAStandardReportForAMemberAndAnAddressThatMustConfirm() throws Exception {
            // GIVEN
            final String partner = outside("partner");

            // WHEN
            final HttpResponse<String> created = create(owner, input("overview", null, "weekly",
                    List.of(ownerEmail.toUpperCase(), partner)));

            // THEN
            assertThat(created.statusCode()).as("status code (%s)", created.body()).isEqualTo(201);
            final JsonNode schedule = json(created);
            assertThat(schedule.get("standard_report").asString()).isEqualTo("overview");
            assertThat(schedule.get("report_id").isNull()).as("report_id").isTrue();
            assertThat(schedule.get("report_name").asString()).isEqualTo("Overview");
            assertThat(statuses(schedule)).as("recipients")
                    .containsExactly(ownerEmail.toUpperCase() + " active", partner + " pending");
            assertThat(Instant.parse(schedule.get("next_run_at").asString())).as("next Monday, 06:00 in Berlin")
                    .isEqualTo(SchedulesOf.nextMonday(today));
            assertThat(schedule.get("last_sent_at").isNull()).as("last_sent_at").isTrue();
            final List<JsonNode> confirmations = emails(partner);
            assertThat(confirmations).as("emails to the partner").hasSize(1);
            assertThat(confirmations.getFirst().get("template").asString()).isEqualTo("report-confirmation");
            final JsonNode variables = confirmations.getFirst().get("variables");
            assertThat(variables.get("site_name").asString()).isEqualTo("Shop");
            assertThat(variables.get("report_name").asString()).isEqualTo("Overview");
            assertThat(variables.get("frequency").asString()).isEqualTo("every week");
            assertThat(variables.get("confirm_url").asString())
                    .startsWith("https://app.example.com/emails/confirm#token=");
            assertThat(confirmations.getFirst().get("unsubscribe_url").isNull()).as("unsubscribe link").isTrue();
            assertThat(emails(ownerEmail)).as("emails to the member").isEmpty();
            assertThat(json(send("GET", schedules(), owner, null)).get("data").get(0)).as("listed")
                    .isEqualTo(schedule);
            assertThat(jdbc.queryForList("SELECT action FROM audit_log WHERE target_id = ?::uuid", String.class,
                    site)).contains("report_schedule.created");
        }

        @Test
        void shouldScheduleACustomReportUnderItsName() throws Exception {
            // GIVEN
            final String report = customReport("Docs readers", "totals", null, List.of("visitors"));

            // WHEN
            final HttpResponse<String> created = create(owner, input(null, report, "monthly", List.of(ownerEmail)));

            // THEN
            assertThat(created.statusCode()).as("status code (%s)", created.body()).isEqualTo(201);
            final JsonNode schedule = json(created);
            assertThat(schedule.get("standard_report").isNull()).as("standard_report").isTrue();
            assertThat(schedule.get("report_id").asString()).isEqualTo(report);
            assertThat(schedule.get("report_name").asString()).isEqualTo("Docs readers");
            assertThat(Instant.parse(schedule.get("next_run_at").asString())).as("the 1st of next month, 06:00")
                    .isEqualTo(today.withDayOfMonth(1).plusMonths(1).atTime(6, 0).atZone(StatsDataset.BERLIN)
                            .toInstant());
        }

        @Test
        void shouldListEveryProblemOfTheInput() throws Exception {
            // WHEN
            final HttpResponse<String> neither = create(owner, input(null, null, "daily", List.of(ownerEmail)));
            final HttpResponse<String> both = create(owner, input("overview", customReport("A", "totals", null,
                    List.of("visitors")), "daily", List.of(ownerEmail)));
            final HttpResponse<String> unknown = create(owner, input(null, UUID.randomUUID().toString(), "daily",
                    List.of(outside("a"), outside("A").toUpperCase())));
            final HttpResponse<String> invalid = create(owner, input("overview", null, "daily",
                    List.of("not an address")));
            final HttpResponse<String> named = create(owner, input("overview", null, "daily",
                    List.of("Ada <" + outside("ada") + ">")));

            // THEN
            assertThat(pointers(neither)).as("neither report").containsExactly("/standard_report");
            assertThat(pointers(both)).as("both reports").containsExactly("/report_id");
            assertThat(unknown.statusCode()).as("status code (%s)", unknown.body()).isEqualTo(422);
            assertThat(pointers(unknown)).as("an unknown report and an address twice, regardless of case")
                    .containsExactly("/report_id", "/recipients/1");
            assertThat(invalid.statusCode()).as("status code of an invalid address (%s)", invalid.body())
                    .isEqualTo(422);
            assertThat(pointers(invalid)).as("pointers of an invalid address").isNotEmpty()
                    .allMatch(pointer -> pointer.startsWith("/recipients"));
            assertThat(named.statusCode()).as("status code of a display name (%s)", named.body()).isEqualTo(422);
            assertThat(json(send("GET", schedules(), owner, null)).get("data").size()).as("schedules").isZero();
            assertThat(emails(outside("a"))).as("emails").isEmpty();
        }

        @Test
        void shouldLetOnlyOwnersAndAdminsSchedule() throws Exception {
            // GIVEN
            final String viewer = member("viewer");
            final String admin = member("admin");
            final String id = json(create(owner, input("overview", null, "daily", List.of(ownerEmail))))
                    .get("id").asString();
            final String body = JSON.writeValueAsString(input("locations", null, "weekly", List.of(ownerEmail)));

            // THEN
            for (final HttpResponse<String> refused : List.of(send("GET", schedules(), viewer, null),
                    send("POST", schedules(), viewer, body), send("PUT", schedules() + "/" + id, viewer, body),
                    send("DELETE", schedules() + "/" + id, viewer, null))) {
                assertThat(refused.statusCode()).as("status code for a viewer (%s)", refused.body()).isEqualTo(403);
            }
            assertThat(send("PUT", schedules() + "/" + id, admin, body).statusCode()).as("an admin's change")
                    .isEqualTo(200);
            assertThat(send("GET", schedules(), admin, null).statusCode()).as("an admin's list").isEqualTo(200);
            assertThat(send("DELETE", schedules() + "/" + id, admin, null).statusCode()).as("an admin's delete")
                    .isEqualTo(204);
            assertThat(send("DELETE", schedules() + "/" + id, owner, null).statusCode()).as("deleted again")
                    .isEqualTo(404);
            assertThat(jdbc.queryForList("SELECT action FROM audit_log WHERE target_id = ?::uuid ORDER BY id",
                    String.class, site)).containsSubsequence("report_schedule.created", "report_schedule.updated",
                    "report_schedule.deleted");
        }

        @Test
        void shouldLimitTheSchedulesOfASite() throws Exception {
            // GIVEN the most schedules
            for (int i = 0; i < ReportSchedules.MAX_SCHEDULES; i++) {
                jdbc.update("""
                        INSERT INTO report_schedules (site_id, standard_report, frequency, next_run_at)
                        VALUES (?::uuid, 'overview', 'daily', now() + interval '1 day')""", site);
            }

            // WHEN
            final HttpResponse<String> refused = create(owner, input("overview", null, "daily", List.of(ownerEmail)));

            // THEN
            assertThat(refused.statusCode()).as("status code (%s)", refused.body()).isEqualTo(409);
            assertThat(json(refused).get("code").asString()).isEqualTo("conflict");
        }

        @Test
        void shouldKeepTheStateOfRecipientsThatStayWhenChanged() throws Exception {
            // GIVEN a schedule with a confirmed, an unsubscribed and a pending address
            final String confirmed = outside("confirmed");
            final String unsubscribed = outside("unsubscribed");
            final String removed = outside("removed");
            final String added = outside("added");
            final JsonNode schedule = json(create(owner, input("overview", null, "daily",
                    List.of(confirmed, unsubscribed, removed))));
            final String id = schedule.get("id").asString();
            assertThat(publicPost("confirm", confirmToken(confirmed)).statusCode()).isEqualTo(200);
            assertThat(publicPost("unsubscribe", unsubscribeToken(unsubscribed)).statusCode()).isEqualTo(200);

            // WHEN the frequency changes, one address is removed and one added, and the unsubscribed one is sent again
            final HttpResponse<String> changed = send("PUT", schedules() + "/" + id, owner,
                    JSON.writeValueAsString(input("acquisition", null, "weekly",
                            List.of(added, unsubscribed.toUpperCase(), confirmed))));

            // THEN
            assertThat(changed.statusCode()).as("status code (%s)", changed.body()).isEqualTo(200);
            final JsonNode updated = json(changed);
            assertThat(statuses(updated)).as("recipients")
                    .containsExactly(confirmed + " active", unsubscribed + " unsubscribed", added + " pending");
            assertThat(updated.get("report_name").asString()).isEqualTo("Acquisition");
            assertThat(Instant.parse(updated.get("next_run_at").asString())).as("next run of the new frequency")
                    .isEqualTo(SchedulesOf.nextMonday(today));
            assertThat(emails(added)).as("confirmation of the added address").hasSize(1);
            assertThat(emails(unsubscribed)).as("emails to the unsubscribed address, only the first confirmation")
                    .hasSize(1);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM report_schedule_recipients WHERE email = ?",
                    Integer.class, removed)).as("the removed address").isZero();
        }

        @Test
        void shouldDeleteTheSchedulesOfADeletedCustomReport() throws Exception {
            // GIVEN
            final String report = customReport("Pages", "breakdown", "page", List.of("visitors"));
            assertThat(create(owner, input(null, report, "daily", List.of(ownerEmail))).statusCode()).isEqualTo(201);

            // WHEN
            assertThat(send("DELETE", "/api/v1/sites/" + site + "/reports/" + report, owner, null).statusCode())
                    .isEqualTo(204);

            // THEN
            assertThat(json(send("GET", schedules(), owner, null)).get("data").size()).as("schedules").isZero();
        }
    }

    @Nested
    class Links {

        @Test
        void shouldConfirmAnAddressWithoutSigningIn() throws Exception {
            // GIVEN
            final String partner = outside("partner");
            create(owner, input("overview", null, "weekly", List.of(partner)));
            final String token = confirmToken(partner);

            // WHEN
            final HttpResponse<String> confirmed = publicPost("confirm", token);

            // THEN
            assertThat(confirmed.statusCode()).as("status code (%s)", confirmed.body()).isEqualTo(200);
            final JsonNode subscription = json(confirmed);
            assertThat(subscription.get("email").asString()).isEqualTo(partner);
            assertThat(subscription.get("site_name").asString()).isEqualTo("Shop");
            assertThat(subscription.get("report_name").asString()).isEqualTo("Overview");
            assertThat(subscription.get("frequency").asString()).isEqualTo("weekly");
            assertThat(subscription.get("status").asString()).isEqualTo("active");
            assertThat(statuses(json(send("GET", schedules(), owner, null)).get("data").get(0))).as("listed")
                    .containsExactly(partner + " active");
            assertThat(publicPost("confirm", token).statusCode()).as("confirmed again").isEqualTo(200);
            assertProblem(publicPost("confirm", ReportSchedules.token()), 404, "not_found");
            assertProblem(publicPost("confirm", unsubscribeToken(partner)), 404, "not_found");
        }

        @Test
        void shouldRefuseAnExpiredConfirmationLink() throws Exception {
            // GIVEN a confirmation sent 15 days ago
            final String partner = outside("partner");
            create(owner, input("overview", null, "weekly", List.of(partner)));
            final String token = confirmToken(partner);
            jdbc.update("UPDATE report_schedule_recipients SET confirm_sent_at = now() - interval '15 days' "
                    + "WHERE email = ?", partner);

            // THEN
            assertProblem(publicPost("confirm", token), 404, "not_found");
            assertThat(statuses(json(send("GET", schedules(), owner, null)).get("data").get(0))).as("listed")
                    .containsExactly(partner + " pending");
        }

        @Test
        void shouldUnsubscribeWithoutSigningIn() throws Exception {
            // GIVEN
            create(owner, input("engagement", null, "daily", List.of(ownerEmail)));
            final String token = unsubscribeToken(ownerEmail);

            // WHEN
            final HttpResponse<String> unsubscribed = publicPost("unsubscribe", token);

            // THEN
            assertThat(unsubscribed.statusCode()).as("status code (%s)", unsubscribed.body()).isEqualTo(200);
            assertThat(json(unsubscribed).get("status").asString()).isEqualTo("unsubscribed");
            assertThat(json(unsubscribed).get("report_name").asString()).isEqualTo("Engagement");
            assertThat(statuses(json(send("GET", schedules(), owner, null)).get("data").get(0))).as("listed")
                    .containsExactly(ownerEmail + " unsubscribed");
            assertThat(publicPost("unsubscribe", token).statusCode()).as("unsubscribed again").isEqualTo(200);
            assertProblem(publicPost("unsubscribe", ReportSchedules.token()), 404, "not_found");
            final HttpResponse<String> invalid = publicPost("unsubscribe", "short");
            assertThat(invalid.statusCode()).as("status code of a short token (%s)", invalid.body()).isEqualTo(422);
        }
    }

    @Nested
    class Sending {

        /** 06:30 today in Berlin: today's runs are due. */
        private Instant morning() {
            return today.atTime(6, 30).atZone(StatsDataset.BERLIN).toInstant();
        }

        @Test
        void shouldWriteToEachRecipientInTheirLanguage() throws Exception {
            // GIVEN a member who reads German, who also adds an address without an account
            jdbc.update("UPDATE users SET locale = 'de-DE' WHERE lower(email) = lower(?)", ownerEmail);
            event(1, today.minusDays(1), "/", "DE");
            event(2, today.minusDays(1), "/", "US");
            event(3, today.minusDays(2), "/", "FR");
            // A filter reads the raw events, as the daily rollup of these days may be stale in a shared database.
            final Map<String, Object> definition = definition("totals", null, List.of("visitors"));
            definition.put("filters", List.of("page:contains:/"));
            final String report = customReport("Daily traffic", definition);
            final String confirmed = outside("confirmed");
            final String id = json(create(owner, input(null, report, "daily", List.of(ownerEmail, confirmed))))
                    .get("id").asString();
            assertThat(emails(confirmed).getFirst().get("language").asString()).as("confirmation")
                    .isEqualTo("de");
            assertThat(emails(confirmed).getFirst().get("variables").get("frequency").asString()).isEqualTo("täglich");
            publicPost("confirm", confirmToken(confirmed));
            due(id, morning());

            // WHEN
            scheduling(morning()).runDue();

            // THEN both get German, the address the language of the member who added it
            for (final String address : List.of(ownerEmail, confirmed)) {
                final JsonNode email = reportEmails(address).getFirst();
                assertThat(email.get("language").asString()).as("language of %s", address).isEqualTo("de");
                assertThat(email.get("variables").get("frequency").asString()).isEqualTo("täglich");
                assertThat(email.get("variables").get("summary").asString())
                        .isEqualTo("Besucher: 2 (+100\u00a0% gegenüber dem Vortag)\n\nGefiltert nach page:contains:/.");
                assertThat(email.get("variables").get("period").asString()).isEqualTo(ReportScheduling.period(
                        new SchedulePeriods.Period(today.minusDays(1), today.minusDays(1)), Language.DE));
            }
        }

        @Test
        void shouldSendTheLastPeriodToActiveRecipientsOnce() throws Exception {
            // GIVEN yesterday's and the day before's events, and a daily custom report
            event(1, today.minusDays(1), "/", "DE");
            event(1, today.minusDays(1), "/docs", "DE");
            event(2, today.minusDays(1), "/", "US");
            event(3, today.minusDays(2), "/", "FR");
            final Map<String, Object> definition = definition("totals", null, List.of("visitors", "pageviews"));
            definition.put("filters", List.of("page:contains:/"));
            final String report = customReport("Daily traffic", definition);
            // AND a member, a confirmed address, a pending one and one that confirmed, then unsubscribed
            final String confirmed = outside("confirmed");
            final String pending = outside("pending");
            final String unsubscribed = outside("unsubscribed");
            final String id = json(create(owner, input(null, report, "daily",
                    List.of(ownerEmail, confirmed, pending, unsubscribed)))).get("id").asString();
            publicPost("confirm", confirmToken(confirmed));
            publicPost("confirm", confirmToken(unsubscribed));
            publicPost("unsubscribe", unsubscribeToken(unsubscribed));
            due(id, morning());

            // WHEN
            scheduling(morning()).runDue();

            // THEN the member and the confirmed address get yesterday's numbers
            final List<JsonNode> sent = reportEmails(ownerEmail);
            assertThat(sent).as("emails to the member").hasSize(1);
            assertThat(reportEmails(confirmed)).as("emails to the confirmed address").hasSize(1);
            assertThat(reportEmails(pending)).as("emails to the pending address").isEmpty();
            assertThat(reportEmails(unsubscribed)).as("emails to the unsubscribed address").isEmpty();
            final JsonNode variables = sent.getFirst().get("variables");
            assertThat(variables.get("site_name").asString()).isEqualTo("Shop");
            assertThat(variables.get("report_name").asString()).isEqualTo("Daily traffic");
            assertThat(variables.get("period").asString()).isEqualTo(ReportScheduling.period(
                    new SchedulePeriods.Period(today.minusDays(1), today.minusDays(1))));
            assertThat(variables.get("frequency").asString()).isEqualTo("every day");
            assertThat(variables.get("summary").asString()).isEqualTo("""
                    Visitors: 2 (+100% on the previous day)
                    Pageviews: 3 (+200% on the previous day)

                    Filtered by page:contains:/.""");
            assertThat(variables.get("report_url").asString()).isEqualTo("https://app.example.com/reports?site="
                    + site + "&tab=custom&report=" + report);
            assertThat(sent.getFirst().get("unsubscribe_url").asString())
                    .isEqualTo("https://app.example.com/emails/unsubscribe#token=" + unsubscribeToken(ownerEmail));
            final JsonNode schedule = json(send("GET", schedules(), owner, null)).get("data").get(0);
            assertThat(Instant.parse(schedule.get("last_sent_at").asString())).isEqualTo(morning());
            assertThat(Instant.parse(schedule.get("next_run_at").asString())).as("tomorrow, 06:00 in Berlin")
                    .isEqualTo(today.plusDays(1).atTime(6, 0).atZone(StatsDataset.BERLIN).toInstant());

            // WHEN it runs again
            scheduling(morning().plusSeconds(60)).runDue();

            // THEN nothing more is sent
            assertThat(reportEmails(ownerEmail)).as("emails after another run").hasSize(1);
        }

        @Test
        void shouldSendTheTopValuesOfABreakdown() throws Exception {
            // GIVEN
            event(1, today.minusDays(1), "/", "DE");
            event(1, today.minusDays(1), "/docs", "DE");
            event(2, today.minusDays(1), "/docs", "US");
            final Map<String, Object> definition = definition("breakdown", "page", List.of("visitors"));
            definition.put("filters", List.of("page:contains:/"));
            final String id = json(create(owner, input(null, customReport("Pages", definition), "daily",
                    List.of(ownerEmail)))).get("id").asString();
            due(id, morning());

            // WHEN
            scheduling(morning()).runDue();

            // THEN
            assertThat(reportEmails(ownerEmail).getFirst().get("variables").get("summary").asString())
                    .isEqualTo("""
                            Top pages:
                            1. /docs: 2 visitors
                            2. /: 1 visitor

                            Filtered by page:contains:/.""");
        }

        @Test
        void shouldSendTheSectionsOfTheStandardReports() throws Exception {
            // GIVEN one schedule per standard report, and a goal
            assertThat(send("POST", "/api/v1/sites/" + site + "/goals", owner, JSON.writeValueAsString(Map.of(
                    "name", "Signup", "type", "event", "event_name", "signup"))).statusCode()).isEqualTo(201);
            final Map<String, String> expected = Map.of(
                    "overview", "Visitors: ", "acquisition", "Top sources:", "engagement", "Views per visit: ",
                    "locations", "Top countries:", "conversions", "Signup: 0 of 0 visits");
            for (final String standard : expected.keySet()) {
                due(json(create(owner, input(standard, null, "weekly", List.of(ownerEmail)))).get("id").asString(),
                        morning());
            }

            // WHEN
            scheduling(morning()).runDue();

            // THEN
            final List<JsonNode> sent = reportEmails(ownerEmail);
            assertThat(sent).as("one email per report").hasSize(expected.size());
            for (final JsonNode email : sent) {
                final String url = email.get("variables").get("report_url").asString();
                final String standard = url.substring(url.indexOf("&tab=") + 5);
                assertThat(email.get("variables").get("summary").asString()).as("summary of %s", standard)
                        .contains(expected.get(standard));
            }
        }

        @Test
        void shouldStopSendingToAFormerMember() throws Exception {
            // GIVEN a member recipient who leaves the organization
            final String admin = member("admin");
            final String adminEmail = json(send("GET", "/api/v1/me", admin, null)).get("email").asString();
            final String id = json(create(owner, input("overview", null, "daily", List.of(adminEmail, ownerEmail))))
                    .get("id").asString();
            jdbc.update("DELETE FROM memberships WHERE organization_id = ? AND user_id = (SELECT id FROM users "
                    + "WHERE email = ?)", organization, adminEmail);
            due(id, morning());

            // WHEN
            scheduling(morning()).runDue();

            // THEN
            assertThat(reportEmails(adminEmail)).as("emails to the former member").isEmpty();
            assertThat(reportEmails(ownerEmail)).as("emails to the owner").hasSize(1);
            assertThat(statuses(json(send("GET", schedules(), owner, null)).get("data").get(0))).as("listed")
                    .containsExactly(adminEmail + " pending", ownerEmail + " active");
        }

        @Test
        void shouldSendEveryPeriodOnceAcrossDaylightSavingChanges() throws Exception {
            // GIVEN a weekly schedule due on the Monday before summer time starts (Sunday, 28 March 2027)
            final String weekly = json(create(owner, input("overview", null, "weekly", List.of(ownerEmail))))
                    .get("id").asString();
            due(weekly, Instant.parse("2027-03-22T05:00:00Z"));

            // WHEN it runs at 06:00 CET
            scheduling(Instant.parse("2027-03-22T05:00:00Z")).runDue();

            // THEN it sends the week before and next runs at 06:00 CEST, an hour earlier in UTC
            assertThat(periods(ownerEmail)).containsExactly("15 March 2027 to 21 March 2027");
            assertThat(nextRun(weekly)).isEqualTo(Instant.parse("2027-03-29T04:00:00Z"));
            scheduling(Instant.parse("2027-03-29T03:59:00Z")).runDue();
            assertThat(periods(ownerEmail)).as("a minute before").hasSize(1);
            scheduling(Instant.parse("2027-03-29T04:00:00Z")).runDue();
            scheduling(Instant.parse("2027-03-29T04:30:00Z")).runDue();
            assertThat(periods(ownerEmail)).containsExactly("15 March 2027 to 21 March 2027",
                    "22 March 2027 to 28 March 2027");
            assertThat(nextRun(weekly)).isEqualTo(Instant.parse("2027-04-05T04:00:00Z"));
            jdbc.update("DELETE FROM report_schedules WHERE id = ?::uuid", weekly);

            // GIVEN a daily schedule due on the Saturday before winter time starts (Sunday, 31 October 2027)
            final String daily = json(create(owner, input("overview", null, "daily", List.of(ownerEmail))))
                    .get("id").asString();
            due(daily, Instant.parse("2027-10-30T04:00:00Z"));

            // WHEN it runs on Saturday and Sunday
            scheduling(Instant.parse("2027-10-30T04:00:00Z")).runDue();
            assertThat(nextRun(daily)).as("Sunday, 06:00 CET").isEqualTo(Instant.parse("2027-10-31T05:00:00Z"));
            scheduling(Instant.parse("2027-10-31T05:00:00Z")).runDue();
            // AND it is due again on Sunday, as after a crash between sending and saving the next run
            due(daily, Instant.parse("2027-10-31T05:00:00Z"));
            scheduling(Instant.parse("2027-10-31T05:30:00Z")).runDue();

            // THEN each day is sent once
            assertThat(periods(ownerEmail).subList(2, periods(ownerEmail).size()))
                    .containsExactly("29 October 2027", "30 October 2027");
            assertThat(nextRun(daily)).isEqualTo(Instant.parse("2027-11-01T05:00:00Z"));
        }

        private ReportScheduling scheduling(final Instant now) {
            return new ReportScheduling(repository, digest, mailer, jobs, properties, transactionManager,
                    Clock.fixed(now, ZoneOffset.UTC));
        }

        private void due(final String scheduleId, final Instant at) {
            jdbc.update("UPDATE report_schedules SET next_run_at = ? WHERE id = ?::uuid", Timestamp.from(at),
                    scheduleId);
        }

        private Instant nextRun(final String scheduleId) {
            return jdbc.queryForObject("SELECT next_run_at FROM report_schedules WHERE id = ?::uuid",
                    Timestamp.class, scheduleId).toInstant();
        }

        private List<String> periods(final String address) {
            return reportEmails(address).stream().map(email -> email.get("variables").get("period").asString())
                    .toList();
        }

        private void event(final long visitor, final LocalDate date, final String path, final String country) {
            final String at = date.atTime(LocalTime.NOON).atZone(StatsDataset.BERLIN).toInstant().toString()
                    .replace("T", " ").replace("Z", "");
            new JdbcTemplate(clickHouse).update("""
                    INSERT INTO events (site_id, environment, local_date, timestamp, received_at, event_id, name,
                        visitor_id, hostname, pathname, country_code, validation_status, ingest_version)
                    VALUES (?, 'production', ?, ?, ?, ?, 'pageview', ?, 'shop.example.com', ?, ?, 'unvalidated',
                        'test')
                    """, site, date.toString(), at, at, UUID.randomUUID().toString(), visitor, path, country);
        }
    }

    /** The next runs of schedules in Berlin. */
    private static final class SchedulesOf {

        private SchedulesOf() {
        }

        static Instant nextMonday(final LocalDate today) {
            return today.with(TemporalAdjusters.next(DayOfWeek.MONDAY)).atTime(6, 0)
                    .atZone(StatsDataset.BERLIN).toInstant();
        }
    }

    private String schedules() {
        return "/api/v1/sites/" + site + "/report-schedules";
    }

    private String outside(final String name) {
        return name + "-" + suffix + OUTSIDE;
    }

    private static Map<String, Object> input(final @Nullable String standard, final @Nullable String reportId,
            final String frequency, final List<String> recipients) {
        final Map<String, Object> input = new LinkedHashMap<>();
        input.put("standard_report", standard);
        input.put("report_id", reportId);
        input.put("frequency", frequency);
        input.put("recipients", recipients);
        return input;
    }

    private static Map<String, Object> definition(final String type, final @Nullable String dimension,
            final List<String> metrics) {
        final Map<String, Object> definition = new LinkedHashMap<>();
        definition.put("type", type);
        if (dimension != null) {
            definition.put("dimension", dimension);
        }
        definition.put("metrics", metrics);
        definition.put("range", Map.of("preset", "30d"));
        definition.put("chart", "table");
        return definition;
    }

    private String customReport(final String name, final String type, final @Nullable String dimension,
            final List<String> metrics) throws IOException, InterruptedException {
        return customReport(name, definition(type, dimension, metrics));
    }

    private String customReport(final String name, final Map<String, Object> definition)
            throws IOException, InterruptedException {
        final HttpResponse<String> created = send("POST", "/api/v1/sites/" + site + "/reports", owner,
                JSON.writeValueAsString(Map.of("name", name, "definition", definition)));
        assertThat(created.statusCode()).as("status code of saving the report (%s)", created.body()).isEqualTo(201);
        return json(created).get("id").asString();
    }

    private HttpResponse<String> create(final String token, final Map<String, Object> input)
            throws IOException, InterruptedException {
        return send("POST", schedules(), token, JSON.writeValueAsString(input));
    }

    /** The emails queued for an address, oldest first, as their job payloads. */
    private List<JsonNode> emails(final String address) {
        return jdbc.queryForList("SELECT payload::text FROM jobs WHERE type = 'email' AND lower(payload->>'to') = "
                + "lower(?) ORDER BY created_at, id", String.class, address).stream().map(JSON::readTree).toList();
    }

    private List<JsonNode> reportEmails(final String address) {
        return emails(address).stream()
                .filter(email -> "scheduled-report".equals(email.get("template").asString())).toList();
    }

    /** The token of the confirmation link sent to an address. */
    private String confirmToken(final String address) {
        final String url = emails(address).stream()
                .filter(email -> "report-confirmation".equals(email.get("template").asString())).findFirst()
                .orElseThrow().get("variables").get("confirm_url").asString();
        return url.substring(url.indexOf("#token=") + 7);
    }

    private String unsubscribeToken(final String address) {
        return jdbc.queryForObject("SELECT unsubscribe_token FROM report_schedule_recipients p JOIN report_schedules s "
                + "ON s.id = p.schedule_id WHERE s.site_id = ?::uuid AND lower(p.email) = lower(?)", String.class,
                site, address);
    }

    /** Calls a link's operation as an email's reader does: without signing in. */
    private HttpResponse<String> publicPost(final String operation, final String token)
            throws IOException, InterruptedException {
        final HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port
                        + "/api/v1/public/report-emails/" + operation))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(Map.of("token", token))))
                .build();
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        }
    }

    private static List<String> statuses(final JsonNode schedule) {
        final List<String> statuses = new ArrayList<>();
        schedule.get("recipients").forEach(recipient -> statuses.add(recipient.get("email").asString() + " "
                + recipient.get("status").asString()));
        return statuses;
    }

    private static List<String> pointers(final HttpResponse<String> response) {
        final List<String> pointers = new ArrayList<>();
        json(response).path("errors").forEach(error -> pointers.add(error.get("pointer").asString()));
        return pointers;
    }

    private static void assertProblem(final HttpResponse<String> response, final int status, final String code) {
        assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(status);
        assertThat(json(response).get("code").asString()).as("reason code").isEqualTo(code);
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
}
