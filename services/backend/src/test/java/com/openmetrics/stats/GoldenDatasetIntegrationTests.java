package com.openmetrics.stats;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.ClickHouse;
import com.openmetrics.Jobs;
import com.openmetrics.MutableClock;
import com.openmetrics.ingest.RecentEventsOnTheClock;
import com.openmetrics.sites.SiteAccess.ReadableSite;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.sql.DataSource;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Golden-dataset tests of every Phase 1 metric (docs/ARCHITECTURE.md sections 6.4 and 16). The hand-checked dataset
 * in {@code tools/golden/phase1.json} is sent through the tracking endpoint to two sites in different timezones, with
 * the application's clock set to each request's time. Every metric must then equal the expected value of the dataset,
 * read from the raw events and, once the daily rollup is built, from the rollup for the built days and from the raw
 * events for the last day.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
    "openmetrics.ingest.trusted-proxies=127.0.0.1,::1",
    "openmetrics.ingest.geoip-database=src/test/resources/geoip/OpenMetrics-City-Test.mmdb"})
@Import({GoldenDatasetIntegrationTests.GoldenClock.class, RecentEventsOnTheClock.class})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class GoldenDatasetIntegrationTests extends AbstractIntegrationTest {

    private static final Path DATASET = Path.of("../../tools/golden/phase1.json");

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final String ENVIRONMENT = "production";

    /** The timeseries metrics of Phase 1; the visit metrics have their own dataset (sessions.json). */
    private static final Set<Metric> PHASE1_TIMESERIES = EnumSet.of(Metric.PAGEVIEWS, Metric.VISITORS,
            Metric.CUSTOM_EVENTS);

    /** Day 4 of the dataset: ten days back, within the retention period and before today in every timezone. */
    private static final LocalDate LAST_DAY = LocalDate.now(ZoneOffset.UTC).minusDays(10);

    /**
     * The clock of ingest and the daily salts, set by the test. Not a {@code @TestConfiguration}, which component
     * scanning would add to every test's application: only {@code @Import} adds it.
     */
    static class GoldenClock {

        @Bean
        @Primary
        MutableClock goldenClock() {
            return new MutableClock(Instant.now());
        }
    }

    /**
     * The days built by this test's rollup run, and nothing else: the window in PostgreSQL is shared with the other
     * test classes, whose days this test must not mark as built.
     */
    private static final class BuiltDays extends RollupWindow {

        private final Map<String, RollupWindow.Days> days = new HashMap<>();

        BuiltDays() {
            super(new JdbcTemplate());
        }

        @Override
        RollupWindow.@Nullable Days read(final String rollup) {
            return null;
        }

        @Override
        RollupWindow.@Nullable Days current(final String rollup) {
            return days.get(rollup);
        }

        @Override
        void built(final String rollup, final LocalDate day) {
            days.merge(rollup, new RollupWindow.Days(day, day), (built, added) -> new RollupWindow.Days(
                    added.from().isBefore(built.from()) ? added.from() : built.from(),
                    added.through().isAfter(built.through()) ? added.through() : built.through()));
        }
    }

    /** A site of the dataset, created for this test. */
    private record GoldenSite(String name, ReadableSite site, String hostname, String key) {
    }

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    @ClickHouse
    private DataSource clickHouse;

    @Autowired
    private StatsProperties limits;

    @Autowired
    private Jobs jobs;

    @Autowired
    private MutableClock clock;

    private JsonNode dataset;

    private final List<GoldenSite> sites = new ArrayList<>();

    /** The event IDs sent, by site and the event's ID in the dataset. */
    private final Map<String, UUID> eventIds = new HashMap<>();

    private Instant now;

    private final BuiltDays built = new BuiltDays();

    /** The repositories the metrics are read from: all raw, and built days from the rollup. */
    private final Map<String, StatsRepository> sources = new LinkedHashMap<>();

    @BeforeAll
    void sendTheDatasetAndBuildTheRollup() throws IOException, InterruptedException {
        dataset = JSON.readTree(DATASET.toFile());
        for (final Map.Entry<String, JsonNode> site : dataset.get("sites").properties()) {
            sites.add(create(site.getKey(), site.getValue().get("timezone").asString()));
        }
        try (HttpClient client = HttpClient.newHttpClient()) {
            for (final JsonNode request : dataset.get("requests")) {
                clock.set(at(request));
                for (final GoldenSite site : sites) {
                    final HttpResponse<String> response = client.send(tracking(site, request),
                            HttpResponse.BodyHandlers.ofString());
                    assertThat(response.statusCode()).as("%s on day %s at %s: %s", site.name(),
                            request.get("day").asInt(), request.get("time").asString(), response.body())
                            .isEqualTo(202);
                }
            }
        }
        now = at(dataset.get("now"));
        clock.set(now);
        sources.put("raw", StatsDataset.raw(clickHouse, limits));
        new DailyRollup(clickHouse, built, jobs, clock).build();
        new BreakdownRollup(clickHouse, built, jobs, clock).build();
        sources.put("rollup", new StatsRepository(clickHouse, limits, built));
    }

    @AfterAll
    void deleteTheSites() {
        final JdbcTemplate events = new JdbcTemplate(clickHouse);
        for (final GoldenSite site : sites) {
            events.update("DELETE FROM events WHERE site_id = ?", site.site().siteId().toString());
            events.update("DELETE FROM events_daily WHERE site_id = ?", site.site().siteId().toString());
            events.update("DELETE FROM breakdowns_daily WHERE site_id = ?", site.site().siteId().toString());
            jdbc.update("DELETE FROM organizations WHERE id = ?", site.site().organizationId());
        }
    }

    private GoldenSite create(final String name, final String timezone) {
        final UUID organization = jdbc.queryForObject(
                "INSERT INTO organizations (name) VALUES ('Golden dataset') RETURNING id", UUID.class);
        final UUID site = jdbc.queryForObject(
                "INSERT INTO sites (organization_id, name, timezone) VALUES (?, ?, ?) RETURNING id", UUID.class,
                organization, name, timezone);
        final String hostname = name.replace('_', '-') + "-" + site.toString().substring(0, 8) + ".example.com";
        jdbc.update("INSERT INTO site_hostnames (site_id, organization_id, hostname) VALUES (?, ?, ?)", site,
                organization, hostname);
        final UUID environment = jdbc.queryForObject(
                "INSERT INTO environments (site_id, name) VALUES (?, ?) RETURNING id", UUID.class, site, ENVIRONMENT);
        final String key = "om_pk_" + UUID.randomUUID().toString().replace("-", "");
        jdbc.update("INSERT INTO tracking_keys (environment_id, key) VALUES (?, ?)", environment, key);
        return new GoldenSite(name, new ReadableSite(organization, site, timezone, "EUR"), hostname, key);
    }

    /** The request of the dataset to the site, as the browser script sends it. */
    private HttpRequest tracking(final GoldenSite site, final JsonNode request) {
        final String origin = "https://" + site.hostname();
        final ArrayNode events = JSON.createArrayNode();
        for (final JsonNode event : request.get("events")) {
            final ObjectNode sent = events.addObject()
                    .put("event_id", eventId(site, event.get("id").asString()).toString())
                    .put("name", event.get("name").asString())
                    .put("url", origin + event.get("path").asString());
            if (event.has("referrer")) {
                final String referrer = event.get("referrer").asString();
                sent.put("referrer", referrer.startsWith("/") ? origin + referrer : referrer);
            }
        }
        final JsonNode visitor = dataset.get("visitors").get(request.get("visitor").asString());
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/t/v1/events?key=" + site.key()))
                .header("Content-Type", "text/plain")
                .header("Origin", origin)
                .header("User-Agent", visitor.get("user_agent").asString())
                .header("X-Forwarded-For", visitor.get("ip").asString())
                .POST(HttpRequest.BodyPublishers.ofString(
                        JSON.writeValueAsString(JSON.createObjectNode().set("events", events))))
                .build();
    }

    /** The same UUIDv7 for every request that sends the dataset's event to the site, as a retry does. */
    private UUID eventId(final GoldenSite site, final String id) {
        return eventIds.computeIfAbsent(site.name() + "/" + id, key -> {
            final UUID random = UUID.randomUUID();
            return new UUID((random.getMostSignificantBits() & ~0xF000L) | 0x7000L,
                    random.getLeastSignificantBits());
        });
    }

    private static LocalDate date(final JsonNode day) {
        return LAST_DAY.minusDays(4 - day.asInt());
    }

    private static Instant at(final JsonNode moment) {
        return date(moment.get("day")).atTime(LocalTime.parse(moment.get("time").asString()))
                .toInstant(ZoneOffset.UTC);
    }

    /** Days 1 to 4 of the dataset in the site's timezone. */
    private StatsRange range(final GoldenSite site) {
        return StatsRange.resolve("custom", LAST_DAY.minusDays(3).toString(), LAST_DAY.toString(),
                ZoneId.of(site.site().timezone()), clock);
    }

    private JsonNode expected(final GoldenSite site) {
        return dataset.get("expected").get(site.name());
    }

    private long aggregate(final StatsRepository source, final GoldenSite site, final Metric metric) {
        return (Long) source.aggregate(site.site(), ENVIRONMENT, range(site), Metric.EVENTS).get(metric);
    }

    private long stored(final GoldenSite site, final String id, final String condition) {
        return new JdbcTemplate(clickHouse).queryForObject("SELECT count() FROM events WHERE site_id = ? "
                + "AND event_id = ? AND " + condition, Long.class, site.site().siteId().toString(),
                eventId(site, id).toString());
    }

    @Test
    void shouldStoreTheDuplicatesAndTheBotTheMetricsLeaveOutAndBuildDaysOneToThree() {
        for (final GoldenSite site : sites) {
            assertThat(stored(site, "e4", "1")).as("%s: retry within the window", site.name()).isEqualTo(1);
            assertThat(stored(site, "e9", "1")).as("%s: twice in one request, then retried after the window",
                    site.name()).isEqualTo(2);
            assertThat(stored(site, "e5", "is_bot")).as("%s: bot", site.name()).isEqualTo(1);
        }
        // Days 1 to 3 are read from the rollups, day 4 (not closed yet at the dataset's now) from the raw events.
        final RollupWindow.Days closed = new RollupWindow.Days(LAST_DAY.minusDays(DailyRollup.RECOMPUTED_DAYS),
                LAST_DAY.minusDays(1));
        assertThat(built.current()).as("built days").isEqualTo(closed);
        for (final Dimension dimension : Dimension.values()) {
            assertThat(built.current(dimension.rollup())).as("built days of %s", dimension).isEqualTo(closed);
        }
    }

    @Test
    void shouldCountPageviews() {
        for (final GoldenSite site : sites) {
            sources.forEach((name, source) -> assertThat(aggregate(source, site, Metric.PAGEVIEWS))
                    .as("%s from %s", site.name(), name)
                    .isEqualTo(expected(site).get("aggregate").get("pageviews").asLong()));
        }
    }

    @Test
    void shouldCountVisitors() {
        for (final GoldenSite site : sites) {
            sources.forEach((name, source) -> assertThat(aggregate(source, site, Metric.VISITORS))
                    .as("%s from %s", site.name(), name)
                    .isEqualTo(expected(site).get("aggregate").get("visitors").asLong()));
        }
    }

    @Test
    void shouldAverageTheDailyVisitors() {
        for (final GoldenSite site : sites) {
            sources.forEach((name, source) -> assertThat(source.aggregate(site.site(), ENVIRONMENT, range(site),
                    Metric.EVENTS).get(Metric.AVERAGE_DAILY_VISITORS))
                    .as("%s from %s", site.name(), name)
                    .isEqualTo(new BigDecimal(expected(site).get("aggregate").get("average_daily_visitors")
                            .asString())));
        }
    }

    @Test
    void shouldCountCustomEvents() {
        for (final GoldenSite site : sites) {
            sources.forEach((name, source) -> assertThat(aggregate(source, site, Metric.CUSTOM_EVENTS))
                    .as("%s from %s", site.name(), name)
                    .isEqualTo(expected(site).get("aggregate").get("custom_events").asLong()));
        }
    }

    @Test
    void shouldCountTheDailyUniqueVisitorsPageviewsAndCustomEventsOfEachDay() {
        for (final GoldenSite site : sites) {
            final ZoneId zone = ZoneId.of(site.site().timezone());
            final List<StatsRepository.Point> points = new ArrayList<>();
            for (final JsonNode day : expected(site).get("timeseries")) {
                final Map<Metric, Number> values = new EnumMap<>(Metric.class);
                for (final Metric metric : PHASE1_TIMESERIES) {
                    values.put(metric, day.get(metric.apiName()).asLong());
                }
                points.add(new StatsRepository.Point(date(day.get("day")).atStartOfDay(zone).toInstant(), values));
            }
            sources.forEach((name, source) -> assertThat(source.timeseries(site.site(), ENVIRONMENT, range(site),
                    Interval.DAY, PHASE1_TIMESERIES)).as("%s from %s", site.name(), name).isEqualTo(points));
        }
    }

    @Test
    void shouldCountTheVisitorsNow() {
        for (final GoldenSite site : sites) {
            sources.forEach((name, source) -> assertThat(source.realtime(site.site(), ENVIRONMENT,
                    now.minus(StatsController.REALTIME_WINDOW), now)).as("%s from %s", site.name(), name)
                    .isEqualTo(expected(site).get("visitors_now").asLong()));
        }
    }

    @ParameterizedTest
    @EnumSource(Dimension.class)
    void shouldBreakDownPageviewsAndVisitors(final Dimension dimension) {
        final String key = dimension.name().toLowerCase(Locale.ROOT);
        for (final GoldenSite site : sites) {
            final List<StatsRepository.Row> rows = new ArrayList<>();
            for (final JsonNode row : expected(site).get("breakdowns").get(key)) {
                rows.add(new StatsRepository.Row(row.get("value").isNull() ? null : row.get("value").asString(),
                        row.get("visitors").asLong(), row.get("pageviews").asLong()));
            }
            sources.forEach((name, source) -> assertThat(source.breakdown(site.site(), ENVIRONMENT, range(site),
                    dimension, 100, 0)).as("%s by %s from %s", site.name(), key, name)
                    .isEqualTo(new StatsRepository.Page<>(rows, false)));
        }
    }

    @Test
    void shouldCountCustomEventsByName() {
        for (final GoldenSite site : sites) {
            final List<StatsRepository.EventRow> rows = new ArrayList<>();
            for (final JsonNode row : expected(site).get("events")) {
                rows.add(new StatsRepository.EventRow(row.get("name").asString(), row.get("custom_events").asLong(),
                        row.get("visitors").asLong()));
            }
            sources.forEach((name, source) -> assertThat(source.events(site.site(), ENVIRONMENT, range(site), 100,
                    0)).as("%s from %s", site.name(), name).isEqualTo(new StatsRepository.Page<>(rows, false)));
        }
    }

    @Test
    void shouldCountOnlyTheEventsThatMatchTheFilters() {
        for (final GoldenSite site : sites) {
            for (final JsonNode filtered : expected(site).get("filtered")) {
                final List<String> texts = new ArrayList<>();
                filtered.get("filters").forEach(text -> texts.add(text.asString()));
                final Filters filters = Filters.parse(texts);
                final JsonNode totals = filtered.get("aggregate");
                final List<StatsRepository.Row> pages = new ArrayList<>();
                for (final JsonNode row : filtered.get("page")) {
                    pages.add(new StatsRepository.Row(row.get("value").asString(), row.get("visitors").asLong(),
                            row.get("pageviews").asLong()));
                }
                final List<StatsRepository.EventRow> events = new ArrayList<>();
                for (final JsonNode row : filtered.get("events")) {
                    events.add(new StatsRepository.EventRow(row.get("name").asString(),
                            row.get("custom_events").asLong(), row.get("visitors").asLong()));
                }
                // The rollup source has days 1 to 3 built, which a filtered query must not read.
                sources.forEach((name, source) -> {
                    final String description = site.name() + " with " + texts + " from " + name;
                    final Map<Metric, @Nullable Number> values = source.aggregate(site.site(), ENVIRONMENT,
                            range(site), EnumSet.of(Metric.VISITORS, Metric.PAGEVIEWS, Metric.CUSTOM_EVENTS), filters);
                    assertThat(values).as(description).containsExactlyInAnyOrderEntriesOf(Map.of(
                            Metric.VISITORS, totals.get("visitors").asLong(),
                            Metric.PAGEVIEWS, totals.get("pageviews").asLong(),
                            Metric.CUSTOM_EVENTS, totals.get("custom_events").asLong()));
                    assertThat(source.timeseries(site.site(), ENVIRONMENT, range(site), Interval.DAY,
                            EnumSet.of(Metric.PAGEVIEWS), filters).stream()
                            .mapToLong(point -> point.values().get(Metric.PAGEVIEWS).longValue()).sum())
                            .as("daily pageviews of %s", description).isEqualTo(totals.get("pageviews").asLong());
                    assertThat(source.breakdown(site.site(), ENVIRONMENT, range(site), Dimension.PAGE, 100, 0,
                            filters)).as("pages of %s", description)
                            .isEqualTo(new StatsRepository.Page<>(pages, false));
                    assertThat(source.events(site.site(), ENVIRONMENT, range(site), 100, 0, filters))
                            .as("events of %s", description).isEqualTo(new StatsRepository.Page<>(events, false));
                });
            }
        }
    }

    @ParameterizedTest
    @EnumSource(Dimension.class)
    void shouldGiveThePageviewsOfABreakdownRowWithItsFilter(final Dimension dimension) {
        for (final GoldenSite site : sites) {
            for (final JsonNode row : expected(site).get("breakdowns").get(dimension.apiName())) {
                if (row.get("value").isNull()) {
                    continue;
                }
                final Filters filters = new Filters(List.of(new Filters.Filter(dimension, Filters.Operator.IS,
                        row.get("value").asString())));
                sources.forEach((name, source) -> assertThat(source.aggregate(site.site(), ENVIRONMENT, range(site),
                        EnumSet.of(Metric.PAGEVIEWS), filters).get(Metric.PAGEVIEWS))
                        .as("%s with %s from %s", site.name(), filters, name)
                        .isEqualTo(row.get("pageviews").asLong()));
            }
        }
    }

    @Test
    void shouldCountTheRangeAndItsComparison() {
        for (final GoldenSite site : sites) {
            final ZoneId zone = ZoneId.of(site.site().timezone());
            for (final JsonNode compared : expected(site).get("comparisons")) {
                // GIVEN
                final StatsRange range = StatsRange.resolve("custom",
                        date(compared.get("range").get("from_day")).toString(),
                        date(compared.get("range").get("to_day")).toString(), zone, clock);
                final String compare = compared.get("compare").asString();
                final String customFrom = date(compared.get("comparison").get("from_day")).toString();
                final String customTo = date(compared.get("comparison").get("to_day")).toString();

                // WHEN
                final StatsRange comparison = "custom".equals(compare)
                        ? range.comparison(compare, customFrom, customTo, clock)
                        : range.comparison(compare, null, null, clock);

                // THEN
                final String description = site.name() + " compared with " + compare;
                assertThat(comparison).as("comparison of %s", description).isNotNull();
                assertThat(comparison.from()).as("from of %s", description).isEqualTo(LocalDate.parse(customFrom));
                assertThat(comparison.to()).as("to of %s", description).isEqualTo(LocalDate.parse(customTo));
                final List<StatsRepository.Point> points = new ArrayList<>();
                for (final JsonNode day : compared.get("comparison_timeseries")) {
                    final Map<Metric, Number> values = new EnumMap<>(Metric.class);
                    for (final Metric metric : PHASE1_TIMESERIES) {
                        values.put(metric, day.get(metric.apiName()).asLong());
                    }
                    points.add(new StatsRepository.Point(date(day.get("day")).atStartOfDay(zone).toInstant(), values));
                }
                sources.forEach((name, source) -> {
                    assertThat(totals(source, site, range)).as("%s, range, from %s", description, name)
                            .isEqualTo(totals(compared.get("aggregate")));
                    assertThat(totals(source, site, comparison)).as("%s, comparison, from %s", description, name)
                            .isEqualTo(totals(compared.get("comparison_aggregate")));
                    assertThat(StatsController.points(comparison, Interval.DAY, PHASE1_TIMESERIES,
                            source.timeseries(site.site(), ENVIRONMENT, comparison, Interval.DAY, PHASE1_TIMESERIES),
                            now)).as("%s, comparison points, from %s", description, name).isEqualTo(points);
                });
            }
        }
    }

    @Test
    void shouldCountTheConversionsOfEachGoal() {
        for (final GoldenSite site : sites) {
            for (final JsonNode expected : expected(site).get("conversions")) {
                // GIVEN
                final List<String> filter = new ArrayList<>();
                expected.get("filters").forEach(value -> filter.add(value.asString()));
                final Filters filters = Filters.parse(filter);
                final List<String> rows = new ArrayList<>();
                expected.get("goals").forEach(row -> rows.add(row.get("goal").asString() + " "
                        + row.get("conversions").asLong() + "/" + row.get("total").asLong() + " "
                        + row.get("conversion_rate").asString()));

                sources.forEach((name, source) -> {
                    // WHEN
                    final List<String> actual = new ArrayList<>();
                    for (final JsonNode goal : dataset.get("goals")) {
                        final GoalRepository.Definition definition = definition(goal);
                        final Metric metric = definition.countBy() == GoalRepository.CountBy.VISITS ? Metric.VISITS
                                : Metric.VISITORS;
                        final long conversions = source.aggregate(site.site(), ENVIRONMENT, range(site),
                                Set.of(metric), filters.withGoal(definition.condition())).get(metric).longValue();
                        final long total = source.aggregate(site.site(), ENVIRONMENT, range(site), Set.of(metric),
                                filters).get(metric).longValue();
                        actual.add(definition.name() + " " + conversions + "/" + total + " "
                                + StatsController.conversionRate(conversions, total).stripTrailingZeros()
                                        .toPlainString());
                    }

                    // THEN
                    assertThat(actual).as("%s conversions with %s, from %s", site.name(), filter, name)
                            .isEqualTo(rows);
                });
            }
        }
    }

    @Test
    void shouldCountTheVisitsAtEachStepOfEachFunnel() {
        for (final GoldenSite site : sites) {
            for (final JsonNode expected : expected(site).get("funnels")) {
                // GIVEN
                final List<String> filter = new ArrayList<>();
                expected.get("filters").forEach(value -> filter.add(value.asString()));
                final Filters filters = Filters.parse(filter);
                final List<String> rows = new ArrayList<>();
                expected.get("funnels").forEach(row -> rows.add(row.get("funnel").asString() + " "
                        + row.get("visits")));

                // WHEN: funnels always read the raw events
                final List<String> actual = new ArrayList<>();
                for (final JsonNode funnel : dataset.get("funnels")) {
                    final List<Filters.Condition> steps = new ArrayList<>();
                    funnel.get("steps").forEach(step -> steps.add(new FunnelRepository.Step(
                            FunnelRepository.StepType.valueOf(step.get("type").asString().toUpperCase(Locale.ROOT)),
                            step.has("path") ? step.get("path").asString() : null,
                            step.has("event_name") ? step.get("event_name").asString() : null).condition()));
                    final List<Long> visits = sources.get("raw").funnel(site.site(), ENVIRONMENT, range(site), steps,
                            filters);
                    actual.add(funnel.get("name").asString() + " " + visits.toString().replace(" ", ""));
                }

                // THEN
                assertThat(actual).as("%s funnels with %s", site.name(), filter).isEqualTo(rows);
            }
        }
    }

    private static GoalRepository.Definition definition(final JsonNode goal) {
        final GoalRepository.Type type = GoalRepository.Type.valueOf(goal.get("type").asString()
                .toUpperCase(Locale.ROOT));
        return new GoalRepository.Definition(goal.get("name").asString(), type,
                goal.has("path") ? goal.get("path").asString() : null,
                goal.has("event_name") ? goal.get("event_name").asString() : null,
                GoalRepository.CountBy.valueOf(goal.get("count_by").asString().toUpperCase(Locale.ROOT)));
    }

    /** Visitors, average daily visitors, pageviews and custom events of a range, as text for comparison. */
    private static Map<String, String> totals(final StatsRepository source, final GoldenSite site,
            final StatsRange range) {
        final Map<Metric, @Nullable Number> values = source.aggregate(site.site(), ENVIRONMENT, range, Metric.EVENTS);
        return Map.of("visitors", String.valueOf(values.get(Metric.VISITORS)),
                "average_daily_visitors", String.valueOf(values.get(Metric.AVERAGE_DAILY_VISITORS)),
                "pageviews", String.valueOf(values.get(Metric.PAGEVIEWS)),
                "custom_events", String.valueOf(values.get(Metric.CUSTOM_EVENTS)));
    }

    private static Map<String, String> totals(final JsonNode expected) {
        return Map.of("visitors", expected.get("visitors").asString(),
                "average_daily_visitors", expected.get("average_daily_visitors").asString(),
                "pageviews", expected.get("pageviews").asString(),
                "custom_events", expected.get("custom_events").asString());
    }
}
