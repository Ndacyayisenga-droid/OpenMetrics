package com.openmetrics.stats;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.ValidationFailedAssertions;
import com.openmetrics.ClickHouse;
import com.openmetrics.identity.TestIdentityProvider;
import com.openmetrics.sites.SiteAccess.ReadableSite;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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
 * {@code stats/aggregate} and {@code stats/timeseries} end to end, on the events of {@link StatsDataset} for a site
 * created through the API. The dates are 100 days back, which no test builds the rollup for, so they are read from the
 * raw events.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class StatsApiIntegrationTests extends AbstractIntegrationTest {

    private static final TestIdentityProvider IDP = new TestIdentityProvider();

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @DynamicPropertySource
    static void identityProvider(final DynamicPropertyRegistry registry) {
        registry.add("openmetrics.identity.issuer", () -> TestIdentityProvider.ISSUER);
        registry.add("openmetrics.identity.audience", () -> TestIdentityProvider.AUDIENCE);
        registry.add("openmetrics.identity.jwk-set-uri", () -> IDP.url() + "/jwks");
        registry.add("openmetrics.identity.userinfo-uri", () -> IDP.url() + "/userinfo");
    }

    private final LocalDate first = LocalDate.now(StatsDataset.BERLIN).minusDays(100);

    private final LocalDate second = first.plusDays(1);

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    @ClickHouse
    private DataSource clickHouse;

    @Autowired
    private MeterRegistry meters;

    private final List<UUID> sites = new ArrayList<>();

    private String user;

    private ReadableSite site;

    @BeforeEach
    void signUpWithASiteAndItsEvents() throws IOException, InterruptedException {
        user = signedUp();
        site = site(user);
        StatsDataset.insert(clickHouse, site, first, second);
    }

    @AfterEach
    void deleteUsersAndTheirData() {
        for (final UUID id : sites) {
            new JdbcTemplate(clickHouse).update("DELETE FROM events WHERE site_id = ?", id.toString());
        }
        final List<UUID> users = jdbc.queryForList("SELECT id FROM users WHERE idp_issuer = ?", UUID.class,
                TestIdentityProvider.ISSUER);
        for (final UUID id : users) {
            jdbc.update("""
                    DELETE FROM organizations WHERE id IN (SELECT organization_id FROM memberships WHERE user_id = ?)
                    """, id);
        }
        jdbc.update("DELETE FROM users WHERE idp_issuer = ?", TestIdentityProvider.ISSUER);
    }

    private static String signedUp() {
        final String subject = "user-" + UUID.randomUUID();
        IDP.userinfo(subject, Map.of("sub", subject, "email", subject + "@example.com", "email_verified", true,
                "name", "Ada Lovelace"));
        return IDP.token(subject);
    }

    private ReadableSite site(final String token) throws IOException, InterruptedException {
        final String organization = json(get("/api/v1/organizations", token)).get("data").get(0).get("id").asString();
        final HttpRequest request = HttpRequest.newBuilder(
                        URI.create("http://localhost:" + port + "/api/v1/organizations/" + organization + "/sites"))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(Map.of("name", "Shop",
                        "timezone", "Europe/Berlin", "hostnames", List.of("shop.example.com")))))
                .build();
        try (HttpClient client = HttpClient.newHttpClient()) {
            final UUID id = UUID.fromString(
                    json(client.send(request, HttpResponse.BodyHandlers.ofString())).get("id").asString());
            sites.add(id);
            return new ReadableSite(UUID.fromString(organization), id, "Europe/Berlin", "EUR");
        }
    }

    private HttpResponse<String> get(final String path, final String token) throws IOException, InterruptedException {
        final HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Authorization", "Bearer " + token)
                .GET()
                .build();
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        }
    }

    private HttpResponse<String> stats(final String operation, final String query)
            throws IOException, InterruptedException {
        return get("/api/v1/sites/" + site.siteId() + "/stats/" + operation + "?" + query, user);
    }

    private JsonNode ok(final String operation, final String query) throws IOException, InterruptedException {
        final HttpResponse<String> response = stats(operation, query);
        assertThat(response.statusCode()).as("status code of %s", response.body()).isEqualTo(200);
        return json(response);
    }

    /** Adds an environment to {@link #site} through the API and returns its tracking key. */
    private JsonNode addEnvironment(final String name) throws IOException, InterruptedException {
        final HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/sites/"
                        + site.siteId() + "/environments"))
                .header("Authorization", "Bearer " + user)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(Map.of("name", name))))
                .build();
        try (HttpClient client = HttpClient.newHttpClient()) {
            final HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).as("status code of adding the environment").isEqualTo(201);
            return json(response);
        }
    }

    private String custom(final LocalDate from, final LocalDate to) {
        return "range=custom&from=" + from + "&to=" + to;
    }

    private static JsonNode json(final HttpResponse<String> response) {
        return JSON.readTree(response.body());
    }

    private static boolean absent(final JsonNode node, final String field) {
        return node.path(field).isMissingNode() || node.path(field).isNull();
    }

    @Test
    void shouldAggregateTheRange() throws IOException, InterruptedException {
        // WHEN
        final JsonNode aggregate = ok("aggregate", custom(first, second));

        // THEN
        assertThat(aggregate.get("site_id").asString()).as("site").isEqualTo(site.siteId().toString());
        assertThat(aggregate.get("environment").asString()).as("environment").isEqualTo("production");
        final JsonNode range = aggregate.get("range");
        assertThat(List.of(range.get("preset").asString(), range.get("from").asString(), range.get("to").asString(),
                range.get("timezone").asString(), range.get("days").asInt()))
                .as("resolved range")
                .containsExactly("custom", first.toString(), second.toString(), "Europe/Berlin", 2);
        final JsonNode results = aggregate.get("results");
        assertThat(results.get("pageviews").get("value").asLong()).as("pageviews").isEqualTo(4);
        assertThat(results.get("visitors").get("value").asLong()).as("visitors: daily uniques summed").isEqualTo(3);
        assertThat(results.get("average_daily_visitors").get("value").decimalValue())
                .as("average daily visitors").isEqualByComparingTo(new BigDecimal("1.5"));
        assertThat(results.get("custom_events").get("value").asLong()).as("custom events").isEqualTo(1);
        // Visits: visitor 1 at 20:30 and 23:30 on the first day and 09:10 on the second, visitor 2 at 09:50 and at
        // 14:00 (only the signup); every gap is over 30 minutes. All but the signup visit are one pageview.
        assertThat(results.get("visits").get("value").asLong()).as("visits").isEqualTo(5);
        assertThat(results.get("bounce_rate").get("value").decimalValue()).as("bounce rate")
                .isEqualByComparingTo(new BigDecimal("0.8"));
        assertThat(results.get("visit_duration").has("value")).as("visit duration present").isTrue();
        assertThat(results.get("visit_duration").get("value").isNull()).as("visit duration: no visit has two events")
                .isTrue();
        assertThat(results.get("views_per_visit").get("value").decimalValue()).as("views per visit")
                .isEqualByComparingTo(new BigDecimal("0.8"));
    }

    @Test
    void shouldHideDataOlderThanTheSitesRetention() throws IOException, InterruptedException {
        // GIVEN the site's events are 100 days old, and it now keeps one month
        assertThat(ok("aggregate", custom(first, second)).get("results").get("pageviews").get("value").asLong())
                .as("pageviews while the site keeps 24 months").isEqualTo(4);
        jdbc.update("UPDATE sites SET retention_months = 1 WHERE id = ?", site.siteId());
        final LocalDate firstKept = LocalDate.now(StatsDataset.BERLIN).minusMonths(1);

        // WHEN
        final JsonNode preset = ok("aggregate", "range=90d");
        final HttpResponse<String> custom = stats("aggregate", custom(first, second));

        // THEN a preset range is cut to the retention period and shows none of the old events
        assertThat(preset.get("range").get("from").asString()).as("from, cut").isEqualTo(firstKept.toString());
        assertThat(preset.get("results").get("pageviews").get("value").asLong()).as("pageviews").isZero();
        // and a custom range before it is refused
        assertThat(custom.statusCode()).as(custom.body()).isEqualTo(422);
        final JsonNode error = json(custom).get("errors").get(0);
        assertThat(error.get("pointer").asString()).isEqualTo("#/query/from");
        assertThat(error.get("detail").asString()).isEqualTo("from cannot be before " + firstKept
                + ": data is kept for 1 month.");
    }

    @Test
    void shouldReturnTheComparisonWithTheSameMetricsAsItsOwnRange() throws IOException, InterruptedException {
        // WHEN: the second day compared with the first, the previous period of one day
        final JsonNode aggregate = ok("aggregate", custom(second, second)
                + "&compare=previous_period&metrics=visitors,pageviews,bounce_rate");
        final JsonNode alone = ok("aggregate", custom(first, first) + "&metrics=visitors,pageviews,bounce_rate");
        final JsonNode timeseries = ok("timeseries", custom(second, second) + "&compare=custom&compare_from="
                + first + "&compare_to=" + second + "&metrics=pageviews");
        final JsonNode uncompared = ok("aggregate", custom(second, second));

        // THEN
        final JsonNode comparison = aggregate.get("comparison");
        assertThat(List.of(comparison.get("range").get("preset").asString(),
                comparison.get("range").get("from").asString(), comparison.get("range").get("to").asString(),
                comparison.get("range").get("days").asInt()))
                .as("comparison range").containsExactly("custom", first.toString(), first.toString(), 1);
        assertThat(comparison.get("results")).as("comparison results, as the first day's own")
                .isEqualTo(alone.get("results"));
        assertThat(comparison.get("results").propertyNames()).as("comparison metrics")
                .containsExactlyInAnyOrder("visitors", "pageviews", "bounce_rate");
        final JsonNode points = timeseries.get("comparison").get("points");
        assertThat(points.size()).as("comparison points: both days").isEqualTo(2);
        assertThat(points.get(0).get("pageviews").asLong() + points.get(1).get("pageviews").asLong())
                .as("comparison pageviews of both days").isEqualTo(4);
        assertThat(timeseries.get("points").size()).as("points of the range").isEqualTo(1);
        assertThat(uncompared.has("comparison")).as("comparison without compare").isFalse();
    }

    @Test
    void shouldFilterTheComparisonLikeItsRange() throws IOException, InterruptedException {
        // WHEN
        final String filter = "&filter=page:is:/pricing&metrics=visitors,pageviews";
        final JsonNode aggregate = ok("aggregate", custom(second, second) + "&compare=previous_period" + filter);
        final JsonNode alone = ok("aggregate", custom(first, first) + filter);
        final JsonNode unfiltered = ok("aggregate", custom(first, first) + "&metrics=visitors,pageviews");
        final JsonNode timeseries = ok("timeseries", custom(second, second) + "&compare=previous_period" + filter);

        // THEN
        assertThat(alone.get("results")).as("the filter narrows the first day").isNotEqualTo(unfiltered.get("results"));
        assertThat(aggregate.get("comparison").get("results")).as("comparison results, as the first day's filtered")
                .isEqualTo(alone.get("results"));
        assertThat(timeseries.get("comparison").get("points").get(0).get("pageviews").asLong())
                .as("comparison pageviews, filtered")
                .isEqualTo(alone.get("results").get("pageviews").get("value").asLong());
    }

    @Test
    void shouldReturnOnlyTheRequestedMetrics() throws IOException, InterruptedException {
        // WHEN
        final JsonNode results = ok("aggregate", custom(first, second) + "&metrics=visitors,custom_events")
                .get("results");

        // THEN
        assertThat(results.get("visitors").get("value").asLong()).as("visitors").isEqualTo(3);
        assertThat(results.get("custom_events").get("value").asLong()).as("custom events").isEqualTo(1);
        assertThat(absent(results, "pageviews")).as("pageviews absent").isTrue();
        assertThat(absent(results, "average_daily_visitors")).as("average absent").isTrue();
        assertThat(results.has("visits")).as("visits absent").isFalse();
        assertThat(results.has("bounce_rate")).as("bounce rate absent").isFalse();
    }

    @Test
    void shouldReturnOnlyTheRequestedVisitMetrics() throws IOException, InterruptedException {
        // WHEN
        final JsonNode duration = ok("aggregate", custom(first, second) + "&metrics=visit_duration").get("results");
        final JsonNode bounces = ok("aggregate", custom(first, second) + "&metrics=bounce_rate,visits").get("results");

        // THEN
        assertThat(duration.properties()).as("members").extracting(Map.Entry::getKey)
                .containsExactly("visit_duration");
        assertThat(bounces.properties()).as("members").extracting(Map.Entry::getKey)
                .containsExactlyInAnyOrder("visits", "bounce_rate");
        assertThat(bounces.get("bounce_rate").get("value").decimalValue()).as("bounce rate")
                .isEqualByComparingTo(new BigDecimal("0.8"));
    }

    @Test
    void shouldDefaultToTheLast30DaysInTheSiteTimezone() throws IOException, InterruptedException {
        // WHEN
        final JsonNode range = ok("aggregate", "").get("range");

        // THEN
        final LocalDate today = LocalDate.now(StatsDataset.BERLIN);
        assertThat(List.of(range.get("preset").asString(), range.get("from").asString(), range.get("to").asString()))
                .as("default range").containsExactly("30d", today.minusDays(29).toString(), today.toString());
    }

    @Test
    void shouldFillDaysWithoutEventsWithZeros() throws IOException, InterruptedException {
        // WHEN
        final JsonNode timeseries = ok("timeseries", custom(first, second.plusDays(1)));

        // THEN
        assertThat(timeseries.get("interval").asString()).as("interval").isEqualTo("day");
        final List<String> points = new ArrayList<>();
        for (final JsonNode point : timeseries.get("points")) {
            points.add(OffsetDateTime.parse(point.get("start").asString()).toLocalDate() + " "
                    + point.get("pageviews").asLong() + "/" + point.get("visitors").asLong() + "/"
                    + point.get("custom_events").asLong() + "/" + point.get("visits").asLong() + "/"
                    + (point.has("bounce_rate") ? point.get("bounce_rate").decimalValue().toPlainString() : "-"));
        }
        // Bounce rate is absent from a day without visits.
        assertThat(points).as("date pageviews/visitors/custom events/visits/bounce rate").containsExactly(
                first + " 2/1/0/2/1.0", second + " 2/2/1/3/0.667", second.plusDays(1) + " 0/0/0/0/-");
    }

    @Test
    void shouldReturnEveryHourOfTheDayWithTheSiteOffset() throws IOException, InterruptedException {
        // WHEN
        final JsonNode points = ok("timeseries", custom(first, first) + "&interval=hour&metrics=pageviews")
                .get("points");

        // THEN
        assertThat(points).as("hours").hasSize(24);
        final OffsetDateTime start = OffsetDateTime.parse(points.get(0).get("start").asString());
        assertThat(start).as("first hour").isEqualTo(first.atStartOfDay(StatsDataset.BERLIN).toOffsetDateTime());
        final List<Long> pageviews = new ArrayList<>();
        for (final JsonNode point : points) {
            pageviews.add(point.get("pageviews").asLong());
            assertThat(absent(point, "visitors")).as("visitors absent").isTrue();
        }
        assertThat(pageviews.get(20)).as("pageviews 20:00").isEqualTo(1);
        assertThat(pageviews.get(23)).as("pageviews 23:00").isEqualTo(1);
        assertThat(pageviews.stream().mapToLong(Long::longValue).sum()).as("pageviews of the day").isEqualTo(2);
    }

    @Test
    void shouldBreakDownPageviewsPageByPage() throws IOException, InterruptedException {
        // WHEN
        final JsonNode first = ok("breakdown", custom(this.first, second) + "&dimension=page&limit=1");
        final JsonNode next = ok("breakdown", custom(this.first, second) + "&dimension=page&limit=1&cursor="
                + first.get("next_cursor").asString());

        // THEN
        assertThat(first.get("dimension").asString()).as("dimension").isEqualTo("page");
        assertThat(row(first.get("rows").get(0), "value", "visitors", "pageviews")).as("first page")
                .isEqualTo("/ 2 2");
        assertThat(row(next.get("rows").get(0), "value", "visitors", "pageviews")).as("second page")
                .isEqualTo("/pricing 2 2");
        assertThat(next.get("rows")).as("rows of the last page").hasSize(1);
        assertThat(next.get("next_cursor").isNull()).as("no page after the last").isTrue();
    }

    @Test
    void shouldGroupVisitsByTheSourceOfTheirFirstEvent() throws IOException, InterruptedException {
        // WHEN
        final JsonNode breakdown = ok("breakdown", custom(first, second) + "&dimension=source&count=visits");
        final long visits = ok("aggregate", custom(first, second) + "&metrics=visits").get("results").get("visits")
                .get("value").asLong();

        // THEN: visitor 1's three visits (google.com; the site's own shop.example.com and none, both direct) and
        // visitor 2's two (the newsletter, and the signup without a source), each once under its first event's source
        final List<String> rows = new ArrayList<>();
        long sum = 0;
        for (final JsonNode row : breakdown.get("rows")) {
            rows.add((row.get("value").isNull() ? "direct" : row.get("value").asString()) + " "
                    + row(row, "visits", "visitors", "pageviews"));
            sum += row.get("visits").asLong();
        }
        assertThat(rows).containsExactly("direct 3 3 2", "google.com 1 1 1", "newsletter 1 1 1");
        assertThat(sum).as("the rows add up to the visits").isEqualTo(visits);
        assertThat(ok("breakdown", custom(first, second) + "&dimension=source").get("rows").get(0).has("visits"))
                .as("no visits when pageviews are grouped").isFalse();
    }

    @Test
    void shouldCountOnlyTheEventsThatMatchTheFilters() throws IOException, InterruptedException {
        // WHEN
        final JsonNode totals = ok("aggregate", custom(first, second) + "&filter=country:is:DE").get("results");
        final JsonNode rows = ok("breakdown", custom(first, second) + "&dimension=country&filter=page:contains:pric"
                + "&filter=source:is_not:newsletter").get("rows");

        // THEN
        assertThat(List.of("pageviews", "visitors", "custom_events", "visits").stream()
                .map(metric -> totals.get(metric).get("value").asLong()).toList()).containsExactly(3L, 2L, 0L, 3L);
        assertThat(rows).as("only visitor 1's /pricing from google.com").hasSize(1);
        assertThat(row(rows.get(0), "value", "visitors", "pageviews")).isEqualTo("DE 1 1");
    }

    @Test
    void shouldRefuseMoreThanFiveFilters() throws IOException, InterruptedException {
        // WHEN
        final HttpResponse<String> response = stats("aggregate", "filter=country:is:DE"
                + "&filter=country:is:DE".repeat(Filters.MAX));

        // THEN
        assertThat(response.statusCode()).as("status code of %s", response.body()).isEqualTo(422);
        ValidationFailedAssertions.assertValidationFailed(response.body());
        assertThat(json(response).get("errors").get(0).get("pointer").asString()).startsWith("#/query/filter");
    }

    @Test
    void shouldReturnNullForAnUnknownValue() throws IOException, InterruptedException {
        // WHEN
        final JsonNode rows = ok("breakdown", custom(first, second) + "&dimension=country").get("rows");

        // THEN
        assertThat(row(rows.get(0), "value", "visitors", "pageviews")).as("known").isEqualTo("DE 2 3");
        assertThat(rows.get(1).has("value") && rows.get(1).get("value").isNull()).as("unknown is null").isTrue();
    }

    @Test
    void shouldSayWhichLocationDimensionsTheSiteNoLongerCollects() throws IOException, InterruptedException {
        // GIVEN by default every location dimension is collected
        for (final String dimension : List.of("country", "region", "city")) {
            assertThat(ok("breakdown", custom(first, second) + "&dimension=" + dimension).has("not_collected"))
                    .as("%s collected by default", dimension).isFalse();
        }

        // WHEN the site stores the country only, then country and region
        jdbc.update("UPDATE sites SET location_precision = 'country' WHERE id = ?", site.siteId());
        final JsonNode countryOnly = ok("breakdown", custom(first, second) + "&dimension=country");
        final JsonNode regionNotCollected = ok("breakdown", custom(first, second) + "&dimension=region");
        final JsonNode cityNotCollected = ok("breakdown", custom(first, second) + "&dimension=city");
        jdbc.update("UPDATE sites SET location_precision = 'region' WHERE id = ?", site.siteId());
        final JsonNode regionCollected = ok("breakdown", custom(first, second) + "&dimension=region&limit=5");
        final JsonNode cityNotCollectedAtRegion = ok("breakdown", custom(first, second) + "&dimension=city&limit=5");

        // THEN
        assertThat(countryOnly.has("not_collected")).as("country, country only").isFalse();
        assertThat(regionNotCollected.get("not_collected").asBoolean()).as("region, country only").isTrue();
        assertThat(cityNotCollected.get("not_collected").asBoolean()).as("city, country only").isTrue();
        assertThat(regionCollected.has("not_collected")).as("region, region precision").isFalse();
        assertThat(cityNotCollectedAtRegion.get("not_collected").asBoolean()).as("city, region precision").isTrue();
    }

    @Test
    void shouldListCustomEventsByName() throws IOException, InterruptedException {
        // GIVEN: a click by visitor 1 on both days, next to the dataset's signup
        for (final LocalDate day : List.of(first, second)) {
            StatsDataset.insert(new JdbcTemplate(clickHouse), site.siteId(), "production", 1, day, "12:00",
                    "click", "/", "", "", "", "", "", "", false, UUID.randomUUID());
        }

        // WHEN
        final JsonNode events = ok("events", custom(first, second));

        // THEN
        final List<String> rows = new ArrayList<>();
        for (final JsonNode row : events.get("rows")) {
            rows.add(row(row, "name", "custom_events", "visitors"));
        }
        assertThat(rows).as("name custom_events visitors").containsExactly("click 2 2", "signup 1 1");
        assertThat(events.get("next_cursor").isNull()).as("one page").isTrue();
    }

    @Test
    void shouldListTheEntryAndExitPagesWithTheirTimeOnPage() throws IOException, InterruptedException {
        // GIVEN: two minutes after visitor 1's pageview of / on the second day, a pageview of /docs in the same visit
        StatsDataset.insert(new JdbcTemplate(clickHouse), site.siteId(), "production", 1, second, "09:12",
                "pageview", "/docs", "", "", "", "", "", "", false, UUID.randomUUID());

        // WHEN
        final JsonNode pages = ok("pages", custom(first, second));

        // THEN: the visits are 1 at 20:30 (/pricing) and 23:30 (/) on the first day, and on the second day 1 at 09:10
        // (/ then /docs), 2 at 09:50 (/pricing) and 2's signup at 14:00 (no pageview); visitor 3 is a bot
        assertThat(pages.get("sort").asString()).as("default sort").isEqualTo("entries");
        final List<String> rows = new ArrayList<>();
        for (final JsonNode row : pages.get("rows")) {
            rows.add(row.get("page").asString() + " " + row.get("entries").asLong() + " " + row.get("bounce_rate")
                    + " " + row.get("exits").asLong() + " " + row.get("pageviews").asLong() + " "
                    + row.get("time_on_page"));
        }
        assertThat(rows).as("page entries bounce_rate exits pageviews time_on_page")
                .containsExactly("/ 2 0.5 1 2 120", "/pricing 2 1.0 2 2 null", "/docs 0 null 1 1 null");
        assertThat(pages.get("next_cursor").isNull()).as("one page").isTrue();
    }

    @Test
    void shouldSortThePagesAndPageThroughThem() throws IOException, InterruptedException {
        // GIVEN: two single-page visits of /docs by visitor 7, and a visit of / then /docs by visitor 8
        for (final String time : List.of("12:00", "18:00")) {
            StatsDataset.insert(new JdbcTemplate(clickHouse), site.siteId(), "production", 7, second, time,
                    "pageview", "/docs", "", "", "", "", "", "", false, UUID.randomUUID());
        }
        StatsDataset.insert(new JdbcTemplate(clickHouse), site.siteId(), "production", 8, second, "12:00",
                "pageview", "/", "", "", "", "", "", "", false, UUID.randomUUID());
        StatsDataset.insert(new JdbcTemplate(clickHouse), site.siteId(), "production", 8, second, "12:01",
                "pageview", "/docs", "", "", "", "", "", "", false, UUID.randomUUID());

        // WHEN
        final JsonNode byExits = ok("pages", custom(first, second) + "&sort=exits&limit=1");
        final JsonNode next = ok("pages", custom(first, second) + "&sort=exits&limit=1&cursor="
                + byExits.get("next_cursor").asString());

        // THEN: by exits, /docs has 3, then / and /pricing 2 each, / first with 3 pageviews to the 2 of /pricing
        assertThat(byExits.get("sort").asString()).as("sort").isEqualTo("exits");
        assertThat(byExits.get("rows").get(0).get("page").asString()).as("first").isEqualTo("/docs");
        assertThat(next.get("rows").get(0).get("page").asString()).as("second").isEqualTo("/");
    }

    @Test
    void shouldCountVisitorsNow() throws IOException, InterruptedException {
        // GIVEN: visitor 11 two minutes ago, visitor 12 ten minutes ago
        final Instant now = Instant.now();
        recent(11, now.minusSeconds(120));
        recent(12, now.minusSeconds(600));

        // WHEN
        final JsonNode realtime = ok("realtime", "");

        // THEN
        assertThat(realtime.get("visitors_now").asLong()).as("visitors now").isEqualTo(1);
        assertThat(realtime.get("window_minutes").asInt()).as("window").isEqualTo(5);
        assertThat(OffsetDateTime.parse(realtime.get("as_of").asString()).toInstant()).as("as of")
                .isBetween(now.minusSeconds(5), Instant.now());
    }

    @Test
    void shouldReportTheLiveActivityOfTheLast30Minutes() throws IOException, InterruptedException {
        // GIVEN: visitor 21 two minutes ago, visitor 22 ten minutes ago, visitor 23 forty minutes ago
        final Instant now = Instant.now();
        recent(21, now.minusSeconds(120));
        recent(22, now.minusSeconds(600));
        recent(23, now.minusSeconds(2400));

        // WHEN
        final JsonNode live = ok("live", "");

        // THEN: visitors now counts the last 5 minutes, the rest the last 30, minute by minute
        final Instant asOf = OffsetDateTime.parse(live.get("as_of").asString()).toInstant();
        assertThat(asOf).as("as of").isBetween(now.minusSeconds(5), Instant.now());
        assertThat(live.get("visitors_now").asLong()).as("visitors now").isEqualTo(1);
        assertThat(live.get("window_minutes").asInt()).as("window").isEqualTo(5);
        assertThat(live.get("recent_minutes").asInt()).as("recent minutes").isEqualTo(30);
        final JsonNode minutes = live.get("minutes");
        assertThat(minutes.size()).as("minutes").isEqualTo(30);
        assertThat(OffsetDateTime.parse(minutes.get(29).get("minute").asString()).toInstant()).as("last minute")
                .isEqualTo(asOf.truncatedTo(ChronoUnit.MINUTES));
        assertThat(OffsetDateTime.parse(minutes.get(0).get("minute").asString()).toInstant()).as("first minute")
                .isEqualTo(asOf.truncatedTo(ChronoUnit.MINUTES).minus(29, ChronoUnit.MINUTES));
        long pageviews = 0;
        for (final JsonNode minute : minutes) {
            pageviews += minute.get("pageviews").asLong();
        }
        assertThat(pageviews).as("pageviews of the 30 minutes").isEqualTo(2);
        assertThat(live.get("pages").get(0).get("page").asString()).as("top page").isEqualTo("/");
        assertThat(live.get("pages").get(0).get("visitors").asLong()).as("its visitors").isEqualTo(2);
        assertThat(live.get("sources").get(0).get("source").isNull()).as("direct").isTrue();
        assertThat(stats("live", "environment=staging").statusCode()).as("another environment").isEqualTo(404);
    }

    @Test
    void shouldNotFindAnotherEnvironmentForVisitorsNow() throws IOException, InterruptedException {
        assertThat(stats("realtime", "environment=staging").statusCode()).as("status code").isEqualTo(404);
    }

    private void recent(final long visitor, final Instant at) {
        final LocalDateTime local = LocalDateTime.ofInstant(at, StatsDataset.BERLIN);
        StatsDataset.insert(new JdbcTemplate(clickHouse), site.siteId(), "production", visitor, local.toLocalDate(),
                local.toLocalTime().toString(), "pageview", "/", "", "", "", "", "", "", false, UUID.randomUUID());
    }

    private static String row(final JsonNode row, final String... fields) {
        final List<String> values = new ArrayList<>();
        for (final String field : fields) {
            values.add(row.get(field).asString());
        }
        return String.join(" ", values);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            aggregate  | range=week                            | #/query/range    | invalid_format
            aggregate  | range=7d&from=2026-01-01              | #/query/from     | out_of_range
            aggregate  | range=custom                          | #/query/from     | required
            aggregate  | metrics=bounces                       | #/query/metrics  | invalid_format
            timeseries | range=30d&interval=hour               | #/query/interval | out_of_range
            timeseries | interval=minute                       | #/query/interval | invalid_format
            timeseries | metrics=average_daily_visitors        | #/query/metrics  | invalid_format
            breakdown  | range=7d                              | #/query/dimension | required
            breakdown  | dimension=postcode                    | #/query/dimension | invalid_format
            breakdown  | dimension=page&cursor=bm9wZQ          | #/query/cursor   | invalid_format
            breakdown  | dimension=page&count=visits           | #/query/count    | out_of_range
            breakdown  | dimension=source&count=sessions       | #/query/count    | invalid_format
            events     | cursor=bzo5OTk5OTk                    | #/query/cursor   | invalid_format
            events     | range=custom&from=2026-01-01          | #/query/to       | required
            pages      | sort=visitors                         | #/query/sort     | invalid_format
            pages      | limit=101                             | #/query/limit    | out_of_range
            aggregate  | filter=country:equals:DE              | #/query/filter/0 | invalid_format
            timeseries | filter=page:is:/&filter=pathname:is:/ | #/query/filter/1 | invalid_format
            breakdown  | dimension=page&filter=country:is:     | #/query/filter/0 | invalid_format
            events     | filter=country:is                     | #/query/filter/0 | invalid_format
            pages      | filter=country:LIKE:DE                | #/query/filter/0 | invalid_format
            aggregate  | compare=last_week                     | #/query/compare  | invalid_format
            aggregate  | compare=custom&compare_to=2026-01-01  | #/query/compare_from | required
            timeseries | compare_from=2026-01-01               | #/query/compare_from | out_of_range
            timeseries | compare=previous_year&compare_to=2026-01-01 | #/query/compare_to | out_of_range
            """)
    void shouldRejectAnInvalidQuery(final String operation, final String query, final String pointer,
            final String code) throws IOException, InterruptedException {
        // WHEN
        final HttpResponse<String> response = stats(operation, query);

        // THEN
        assertThat(response.statusCode()).as("status code of %s", response.body()).isEqualTo(422);
        final JsonNode problem = json(response);
        ValidationFailedAssertions.assertValidationFailed(response.body());
        assertThat(List.of(problem.get("errors").get(0).get("pointer").asString(),
                problem.get("errors").get(0).get("code").asString())).as("field error").containsExactly(pointer, code);
    }

    @Test
    void shouldRejectAMalformedSiteId() throws IOException, InterruptedException {
        // WHEN
        final HttpResponse<String> response = get("/api/v1/sites/not-a-uuid/stats/aggregate", user);

        // THEN
        assertThat(response.statusCode()).as("status code").isEqualTo(400);
        assertThat(json(response).get("code").asString()).as("code").isEqualTo("bad_request");
    }

    @Test
    void shouldNotFindAnotherEnvironment() throws IOException, InterruptedException {
        // WHEN
        final HttpResponse<String> response = stats("aggregate", "environment=staging");

        // THEN
        assertThat(response.statusCode()).as("status code").isEqualTo(404);
        assertThat(json(response).get("code").asString()).as("code").isEqualTo("not_found");
    }

    @Test
    void shouldCountOnlyTheEventsOfTheRequestedEnvironment() throws IOException, InterruptedException {
        // GIVEN the site gets a staging environment; the dataset has one staging pageview
        addEnvironment("staging");
        final String query = custom(first, second) + "&metrics=pageviews,visitors";

        // WHEN
        final JsonNode staging = ok("aggregate", query + "&environment=staging").get("results");
        final JsonNode production = ok("aggregate", query + "&environment=production").get("results");
        final JsonNode omitted = ok("aggregate", query).get("results");

        // THEN
        assertThat(staging.get("pageviews").get("value").asLong()).as("staging pageviews").isEqualTo(1);
        assertThat(staging.get("visitors").get("value").asLong()).as("staging visitors").isEqualTo(1);
        assertThat(production.get("pageviews").get("value").asLong()).as("production pageviews").isEqualTo(4);
        assertThat(omitted).as("environment omitted").isEqualTo(production);
        assertThat(stats("aggregate", query + "&environment=preview").statusCode()).as("environment the site lacks")
                .isEqualTo(404);
    }

    @Test
    void shouldShowTheEventsSentWithAStagingKeyOnlyInStaging() throws IOException, InterruptedException {
        // GIVEN
        final String key = addEnvironment("staging").get("key").asString();
        final HttpRequest event = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/t/v1/events?key=" + key))
                .header("Origin", "https://shop.example.com")
                .header("Content-Type", "application/json")
                .header("User-Agent", "Mozilla/5.0 (X11; Linux x86_64; rv:128.0) Gecko/20100101 Firefox/128.0")
                .POST(HttpRequest.BodyPublishers.ofString("""
                        {"events":[{"event_id":"0193b9e2-6c1d-7c4a-9f2e-%012x","name":"pageview","url":"https://shop.example.com/staging"}]}"""
                        .formatted(System.nanoTime() & 0xFFFFFFFFFFFFL)))
                .build();

        // WHEN
        try (HttpClient client = HttpClient.newHttpClient()) {
            assertThat(client.send(event, HttpResponse.BodyHandlers.ofString()).statusCode()).as("status code of sending")
                    .isEqualTo(202);
        }

        // THEN
        final String query = "range=today&metrics=pageviews";
        assertThat(ok("aggregate", query + "&environment=staging").get("results").get("pageviews").get("value")
                .asLong()).as("staging pageviews today").isEqualTo(1);
        assertThat(ok("aggregate", query).get("results").get("pageviews").get("value").asLong())
                .as("production pageviews today").isZero();
    }

    @Test
    void shouldNotFindTheSiteOfAnotherOrganization() throws IOException, InterruptedException {
        // GIVEN
        final ReadableSite other = site(signedUp());

        // WHEN
        final HttpResponse<String> response = get("/api/v1/sites/" + other.siteId() + "/stats/aggregate", user);

        // THEN
        assertThat(response.statusCode()).as("status code").isEqualTo(404);
    }

    @Test
    void shouldCacheResultsPerSiteAndQuery() throws IOException, InterruptedException {
        // GIVEN
        final String query = custom(first, second) + "&metrics=pageviews";
        assertThat(ok("aggregate", query).get("results").get("pageviews").get("value").asLong()).as("before")
                .isEqualTo(4);
        StatsDataset.insert(new JdbcTemplate(clickHouse), site.siteId(), "production", 9, first, "12:00",
                "pageview", "/", "", "", "", "desktop", "Firefox", "Linux", false, UUID.randomUUID());

        // WHEN
        final long cached = ok("aggregate", query).get("results").get("pageviews").get("value").asLong();
        final long otherQuery = ok("aggregate", custom(first, second) + "&metrics=pageviews,visitors").get("results")
                .get("pageviews").get("value").asLong();

        // THEN
        assertThat(cached).as("same query within the cache time").isEqualTo(4);
        assertThat(otherQuery).as("other metrics").isEqualTo(5);
    }

    private double count(final String name, final String... tags) {
        final Counter counter = meters.find(name).tags(tags).counter();
        return counter == null ? 0 : counter.count();
    }

    @Test
    void shouldCountTheAnsweredReportsAndTheirFilterFields() throws IOException, InterruptedException {
        // GIVEN
        final String[] breakdown = {"report", "breakdown", "dimension", "country", "range", "custom",
            "compare", "none"};
        final double breakdownsBefore = count(StatsUsage.REQUESTS, breakdown);
        final double pageFiltersBefore = count(StatsUsage.FILTERS, "field", "page");

        // WHEN: one answered breakdown with a filter, and one rejected for its unknown dimension
        ok("breakdown", custom(first, second) + "&dimension=country&filter=page:contains:pric");
        assertThat(stats("breakdown", custom(first, second) + "&dimension=nope").statusCode()).as("rejected")
                .isEqualTo(422);

        // THEN: counted once the response is complete, which may be just after the client has read it
        final long deadline = System.nanoTime() + 5_000_000_000L;
        while (count(StatsUsage.REQUESTS, breakdown) == breakdownsBefore && System.nanoTime() < deadline) {
            Thread.sleep(20);
        }
        assertThat(count(StatsUsage.REQUESTS, breakdown) - breakdownsBefore).as("breakdowns").isEqualTo(1);
        assertThat(count(StatsUsage.FILTERS, "field", "page") - pageFiltersBefore).as("page filters").isEqualTo(1);
        assertThat(count(StatsUsage.REQUESTS, "report", "breakdown", "dimension", "other")).as("rejected request")
                .isZero();
    }
}
