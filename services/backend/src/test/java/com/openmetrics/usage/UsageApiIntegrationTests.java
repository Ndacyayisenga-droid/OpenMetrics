package com.openmetrics.usage;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.ValidationFailedAssertions;
import com.openmetrics.identity.TestIdentityProvider;
import com.openmetrics.plans.Feature;
import com.openmetrics.plans.TestPlans;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Date;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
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
 * {@code GET /api/v1/organizations/{organization_id}/usage} end to end: closed days of the range from the ledger, with
 * adjustments, every environment and deleted sites; open days left out; the default range; invalid ranges; and the
 * organization of another user does not exist for the user.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class UsageApiIntegrationTests extends AbstractIntegrationTest {

    private static final TestIdentityProvider IDP = new TestIdentityProvider();

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @DynamicPropertySource
    static void identityProvider(final DynamicPropertyRegistry registry) {
        registry.add("openmetrics.identity.issuer", () -> TestIdentityProvider.ISSUER);
        registry.add("openmetrics.identity.audience", () -> TestIdentityProvider.AUDIENCE);
        registry.add("openmetrics.identity.jwk-set-uri", () -> IDP.url() + "/jwks");
        registry.add("openmetrics.identity.userinfo-uri", () -> IDP.url() + "/userinfo");
    }

    /** The last day the ledger has closed now. */
    private static final LocalDate CLOSED = UsageMetering.lastClosedDay(Instant.now());

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    private String user;

    private UUID organization;

    @BeforeEach
    void signUp() throws IOException, InterruptedException {
        user = signedUp();
        organization = UUID.fromString(json(send("/api/v1/organizations", user)).get("data").get(0).get("id")
                .asString());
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

    private HttpResponse<String> usage(final @Nullable String query) throws IOException, InterruptedException {
        return send("/api/v1/organizations/" + organization + "/usage" + (query == null ? "" : "?" + query), user);
    }

    private static JsonNode json(final HttpResponse<String> response) {
        return JSON.readTree(response.body());
    }

    private UUID site(final String name) {
        return jdbc.queryForObject("INSERT INTO sites (organization_id, name, timezone) VALUES (?, ?, 'UTC') "
                + "RETURNING id", UUID.class, organization, name);
    }

    private void metered(final UUID organizationId, final UUID siteId, final String environment, final LocalDate day,
            final long billable, final long duplicates, final long rejected) {
        jdbc.update("""
                INSERT INTO usage_daily (organization_id, site_id, environment, day, kind, billable_events,
                    duplicate_events, rejected_events, job_run_id)
                VALUES (?, ?, ?, ?, 'metered', ?, ?, ?, ?)
                """, organizationId, siteId, environment, Date.valueOf(day), billable, duplicates, rejected,
                UUID.randomUUID());
    }

    private static List<Object> counts(final JsonNode node) {
        return List.of(node.get("billable_events").asLong(), node.get("duplicate_events").asLong(),
                node.get("rejected_events").asLong());
    }

    @Test
    void shouldReturnTheCurrentPeriodWithThePlanAndAForecastWhateverTheRange()
            throws IOException, InterruptedException {
        // GIVEN: production and staging events on the closed days of this month, and a plan with allowances
        final LocalDate today = LocalDate.now(ZoneOffset.UTC);
        final LocalDate start = today.withDayOfMonth(1);
        final UUID shop = site("Shop");
        final boolean closedThisMonth = !CLOSED.isBefore(start);
        if (closedThisMonth) {
            metered(organization, shop, "production", start, 400, 3, 2);
            metered(organization, shop, "staging", CLOSED, 40, 0, 0);
        }
        final String plan = new TestPlans(jdbc).onPlan(organization, Map.of(Feature.EVENTS, 10000L,
                Feature.NON_PRODUCTION_EVENTS, 1000L));

        // WHEN: a range of last year
        final HttpResponse<String> response = usage("from=2025-01-01&to=2025-01-31");

        // THEN
        assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(200);
        final JsonNode period = json(response).get("current_period");
        assertThat(period.get("starts_on").asString()).as("start").isEqualTo(start.toString());
        assertThat(period.get("ends_on").asString()).as("end")
                .isEqualTo(start.withDayOfMonth(start.lengthOfMonth()).toString());
        assertThat(period.get("plan").get("id").asString()).as("plan").isEqualTo(plan);
        assertThat(period.get("production_allowance").asLong()).as("production allowance").isEqualTo(10000);
        assertThat(period.get("non_production_allowance").asLong()).as("other allowance").isEqualTo(1000);
        if (closedThisMonth) {
            final long days = CLOSED.getDayOfMonth();
            assertThat(period.get("complete_through").asString()).as("complete through").isEqualTo(CLOSED.toString());
            assertThat(period.get("production_events").asLong()).as("production events").isEqualTo(400);
            assertThat(period.get("non_production_events").asLong()).as("other events").isEqualTo(40);
            assertThat(period.get("production_forecast").asLong()).as("forecast")
                    .isEqualTo((400 * start.lengthOfMonth() + days / 2) / days);
        } else {
            assertThat(period.get("complete_through").isNull()).as("nothing closed yet").isTrue();
            assertThat(period.get("production_forecast").isNull()).as("no forecast yet").isTrue();
        }
    }

    @Test
    void shouldReturnTheQuotaStatesOfTheCurrentPeriod() throws IOException, InterruptedException {
        // GIVEN: a plan with allowances; production refused this period, a state of last period for the others
        new TestPlans(jdbc).onPlan(organization, Map.of(Feature.EVENTS, 1000L));
        final LocalDate start = LocalDate.now(ZoneOffset.UTC).withDayOfMonth(1);
        final LocalDate end = start.withDayOfMonth(start.lengthOfMonth());
        jdbc.update("""
                INSERT INTO organization_quotas (organization_id, scope, period_starts_on, period_ends_on, state,
                    events, allowance, grace_started_at, grace_ends_at, hard_at)
                VALUES (?, 'production', ?, ?, 'hard', 1200, 1000, '2026-01-01T00:00:00Z', '2026-01-08T00:00:00Z',
                    '2026-01-08T01:00:00Z'),
                       (?, 'non_production', ?, ?, 'hard', 50, 0, '2026-01-01T00:00:00Z', '2026-01-08T00:00:00Z',
                    '2026-01-08T01:00:00Z')
                """, organization, Date.valueOf(start), Date.valueOf(end), organization,
                Date.valueOf(start.minusMonths(1)), Date.valueOf(start.minusDays(1)));

        // WHEN
        final HttpResponse<String> response = send("/api/v1/organizations/" + organization + "/quota", user);

        // THEN
        assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(200);
        final JsonNode quota = json(response);
        assertThat(quota.get("period_starts_on").asString()).as("start").isEqualTo(start.toString());
        assertThat(quota.get("period_ends_on").asString()).as("end").isEqualTo(end.toString());
        final JsonNode production = quota.get("production");
        assertThat(production.get("state").asString()).as("production state").isEqualTo("hard");
        assertThat(production.get("allowance").asLong()).as("production allowance").isEqualTo(1000);
        assertThat(production.get("grace_ends_at").asString()).as("grace ended")
                .isEqualTo("2026-01-08T00:00:00Z");
        assertThat(production.get("refused_until").asString()).as("refused until")
                .isEqualTo(end.plusDays(1) + "T00:00:00Z");
        final JsonNode others = quota.get("non_production");
        assertThat(others.get("state").asString()).as("last period's state does not count").isEqualTo("normal");
        assertThat(others.get("allowance").asLong()).as("not included in the plan").isZero();
        assertThat(others.get("refused_until").isNull()).as("not refused").isTrue();
        assertThat(others.get("grace_ends_at").isNull()).as("no grace period").isTrue();
    }

    @Test
    void shouldSumTheClosedDaysOfTheRangePerDayAndPerSite() throws IOException, InterruptedException {
        // GIVEN: two days of a shop (two environments, an adjustment), a deleted site, another organization's site,
        // and an open day closed early by a deletion
        final LocalDate first = CLOSED.minusDays(2);
        final UUID shop = site("Shop");
        final UUID blog = site("Blog");
        metered(organization, shop, "production", first, 100, 2, 5);
        metered(organization, shop, "staging", first, 10, 0, 0);
        metered(organization, shop, "production", CLOSED, 300, 1, 0);
        jdbc.update("""
                INSERT INTO usage_daily (organization_id, site_id, environment, day, kind, billable_events,
                    duplicate_events, rejected_events, reason)
                VALUES (?, ?, 'production', ?, 'adjustment', -50, 0, 0, 'Load test')
                """, organization, shop, Date.valueOf(CLOSED));
        final UUID deleted = UUID.randomUUID();
        metered(organization, deleted, "production", first, 400, 0, 1);
        metered(UUID.randomUUID(), blog, "production", first, 9_999, 0, 0);
        metered(organization, blog, "production", CLOSED.plusDays(1), 7, 0, 0);

        // WHEN
        final HttpResponse<String> response = usage("from=" + first + "&to=" + CLOSED.plusDays(1));

        // THEN
        assertThat(response.statusCode()).as("status").isEqualTo(200);
        final JsonNode usage = json(response);
        assertThat(usage.get("organization_id").asString()).isEqualTo(organization.toString());
        assertThat(usage.get("from").asString()).isEqualTo(first.toString());
        assertThat(usage.get("to").asString()).isEqualTo(CLOSED.plusDays(1).toString());
        assertThat(usage.get("ledger_complete_through").asString()).isEqualTo(CLOSED.toString());
        assertThat(counts(usage.get("totals"))).as("totals").isEqualTo(List.of(760L, 3L, 6L));
        assertThat(usage.get("days").valueStream().map(day -> List.of(day.get("date").asString(), counts(day))))
                .as("every closed day, the open one left out").containsExactly(
                        List.of(first.toString(), List.of(510L, 2L, 6L)),
                        List.of(first.plusDays(1).toString(), List.of(0L, 0L, 0L)),
                        List.of(CLOSED.toString(), List.of(250L, 1L, 0L)));
        assertThat(usage.get("sites").valueStream().map(site -> List.of(site.get("site_id").asString(),
                site.get("site_name").isNull() ? "deleted" : site.get("site_name").asString(), counts(site))))
                .as("sites, most billable first").containsExactly(
                        List.of(deleted.toString(), "deleted", List.of(400L, 0L, 1L)),
                        List.of(shop.toString(), "Shop", List.of(360L, 3L, 5L)));
    }

    @Test
    void shouldIncludeNoDayWhileNoneOfTheRangeIsClosed() throws IOException, InterruptedException {
        // WHEN
        final JsonNode usage = json(usage("from=" + CLOSED.plusDays(1) + "&to=" + CLOSED.plusDays(1)));

        // THEN
        assertThat(usage.get("ledger_complete_through").isNull()).as("ledger_complete_through is null").isTrue();
        assertThat(usage.get("days").isEmpty()).as("days").isTrue();
        assertThat(usage.get("sites").isEmpty()).as("sites").isTrue();
        assertThat(counts(usage.get("totals"))).isEqualTo(List.of(0L, 0L, 0L));
    }

    @Test
    void shouldDefaultToTheCurrentMonth() throws IOException, InterruptedException {
        // WHEN
        final JsonNode usage = json(usage(null));

        // THEN
        final LocalDate today = LocalDate.now(ZoneOffset.UTC);
        assertThat(usage.get("from").asString()).isEqualTo(today.withDayOfMonth(1).toString());
        assertThat(usage.get("to").asString()).isEqualTo(today.toString());
    }

    @Test
    void shouldRefuseARangeThatEndsBeforeItStartsOrIsLongerThanAYear() throws IOException, InterruptedException {
        // WHEN
        final HttpResponse<String> backwards = usage("from=2026-12-02&to=2026-12-01");
        final HttpResponse<String> longest = usage("from=2025-12-01&to=2026-12-01");
        final HttpResponse<String> tooLong = usage("from=2025-12-01&to=2026-12-02");

        // THEN
        assertThat(backwards.statusCode()).as("to before from").isEqualTo(422);
        assertThat(json(backwards).get("errors").get(0).get("pointer").asString()).isEqualTo("#/query/to");
        assertThat(longest.statusCode()).as("366 days").isEqualTo(200);
        assertThat(tooLong.statusCode()).as("367 days").isEqualTo(422);
        assertThat(json(tooLong).get("code").asString()).isEqualTo("validation_failed");
        ValidationFailedAssertions.assertValidationFailed(tooLong.body());
    }

    @Test
    void shouldNotShowTheUsageOfAnotherUsersOrganization() throws IOException, InterruptedException {
        // WHEN
        final HttpResponse<String> response = send("/api/v1/organizations/" + organization + "/usage", signedUp());

        // THEN
        assertThat(response.statusCode()).as("status").isEqualTo(404);
        assertThat(json(response).get("code").asString()).isEqualTo("not_found");
    }
}
