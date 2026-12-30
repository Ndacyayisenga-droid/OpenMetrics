package com.openmetrics.stats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.openmetrics.FieldError;
import com.openmetrics.ValidationFailedException;
import com.openmetrics.sites.SiteAccess.ReadableSite;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.util.unit.DataSize;

/** The SQL of {@link StatsQueries} and the allow-lists of names. Running it: StatsQueriesIntegrationTests. */
class StatsQueriesTests {

    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

    private static final ReadableSite SITE = new ReadableSite(UUID.randomUUID(),
            UUID.fromString("0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01"), BERLIN.getId(), "EUR");

    private static final StatsQueries QUERIES = new StatsQueries(
            new StatsProperties(Duration.ofSeconds(5), 1_000_000, DataSize.ofMegabytes(512)));

    /** The timeseries metrics computed from events. */
    private static final Set<Metric> EVENT_TIMESERIES = EnumSet.of(Metric.PAGEVIEWS, Metric.VISITORS,
            Metric.CUSTOM_EVENTS);

    private static StatsRange range(final String preset) {
        return StatsRange.resolve(preset, null, null, BERLIN,
                Clock.fixed(Instant.parse("2026-12-17T10:00:00Z"), ZoneOffset.UTC));
    }

    @Test
    void shouldBindEveryValueAndPutOnlyAllowListedTextIntoTheSql() {
        // GIVEN: values that would break out of a string literal
        final String environment = "prod' OR 1=1 --";

        // WHEN
        final StatsQueries.Query query = QUERIES.breakdown(SITE, environment, range("7d"), Dimension.REFERRER, 10,
                20, Filters.NONE, null);

        // THEN
        assertThat(query.sql()).doesNotContain(environment, SITE.siteId().toString(), "2026-12-11", "2026-12-17")
                .contains("site_id = ? AND environment = ? AND local_date BETWEEN ? AND ? AND NOT is_bot",
                        "AND name = 'pageview'", Dimension.REFERRER.expression(), "LIMIT ? OFFSET ?");
        assertThat(query.parameters()).containsExactly(SITE.siteId().toString(), environment, "2026-12-11",
                "2026-12-17", 11, 20L);
    }

    @Test
    void shouldBindTheLiveActivitysFiltersAfterItsWindow() {
        // GIVEN: a filter whose value would break out of a string literal
        final Filters filters = Filters.parse(List.of("country:is:DE' OR 1=1 --"));
        final Instant from = Instant.parse("2026-12-17T09:30:00Z");
        final Instant to = Instant.parse("2026-12-17T10:00:00Z");

        // WHEN
        final List<StatsQueries.Query> queries = List.of(QUERIES.realtime(SITE, "production", from, to, filters),
                QUERIES.liveMinutes(SITE, "production", from, to, filters),
                QUERIES.livePages(SITE, "production", from, to, filters),
                QUERIES.liveSources(SITE, "production", from, to, filters));

        // THEN
        for (final StatsQueries.Query query : queries) {
            assertThat(query.sql()).as(query.sql()).doesNotContain("DE'")
                    .contains("timestamp <= ? AND ifNull((nullIf(country_code, '')) = ?, 0)");
            assertThat(query.parameters()).as(query.sql()).endsWith("2026-12-17 10:00:00.000", "DE' OR 1=1 --");
        }
    }

    @Test
    void shouldCountTheConversionsOfEveryGoalInOneQueryAndBindTheGoalsValuesFirst() {
        // GIVEN two goals and a filter
        final Filters filters = Filters.parse(List.of("country:is:DE"));
        final List<Filters.Condition> goals = List.of(
                new Filters.Condition("name = 'pageview' AND pathname LIKE ?", List.of("/pricing%")),
                new Filters.Condition("name = ?", List.of("signup")));

        // WHEN
        final StatsQueries.Query visitors = QUERIES.goalVisitors(SITE, "production", range("7d"), filters, goals);
        final StatsQueries.Query visits = QUERIES.goalVisits(SITE, "production", range("7d"), filters, goals);

        // THEN a column per goal; the goals' values come before the range's and the filter's
        assertThat(visitors.sql()).contains("uniqExactIf(local_date, visitor_id, (name = 'pageview' AND pathname LIKE ?))"
                + " AS goal_0", "AS goal_1").doesNotContain("events_daily", "/pricing");
        assertThat(visitors.parameters()).containsExactly("/pricing%", "signup", SITE.siteId().toString(),
                "production", "2026-12-11", "2026-12-17", "DE");
        assertThat(visits.sql()).contains("countIf(goal_events_0 > 0) AS goal_0", "countIf(goal_events_1 > 0) AS goal_1",
                "WHERE start_date BETWEEN ? AND ?").doesNotContain("FROM sessions ");
        assertThat(visits.parameters()).containsExactly("DE", "/pricing%", "DE", "signup", SITE.siteId().toString(),
                "production", "2026-12-10", "2026-12-18", "2026-12-11", "2026-12-17");
        assertThatThrownBy(() -> QUERIES.goalVisits(SITE, "production", range("7d"), filters, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldReadTheRawEventsWithFiltersAndBindTheirValuesAfterTheRangesValues() {
        // GIVEN: every day of the range built, and a filter whose value would break out of a string literal
        final RollupWindow.Days built = new RollupWindow.Days(LocalDate.parse("2026-12-01"),
                LocalDate.parse("2026-12-31"));
        final Filters filters = Filters.parse(List.of("country:is:DE' OR 1=1 --", "page:contains:/docs"));
        final String conditions = " AND ifNull((nullIf(country_code, '')) = ?, 0)"
                + " AND ifNull(positionCaseInsensitiveUTF8((pathname), ?) > 0, 0)";
        final List<Object> raw = List.of(SITE.siteId().toString(), "production", "2026-12-11", "2026-12-17",
                "DE' OR 1=1 --", "/docs");

        // WHEN
        final List<StatsQueries.Query> queries = List.of(
                QUERIES.aggregate(SITE, "production", range("7d"), Metric.EVENTS, filters, built),
                QUERIES.timeseries(SITE, "production", range("7d"), Interval.DAY, EVENT_TIMESERIES, filters, built),
                QUERIES.breakdown(SITE, "production", range("7d"), Dimension.PAGE, 10, 0, filters, built),
                QUERIES.events(SITE, "production", range("7d"), 10, 0, filters, built));

        // THEN
        for (final StatsQueries.Query query : queries) {
            assertThat(query.sql()).as(query.sql()).doesNotContain("events_daily", "breakdowns_daily", "DE'")
                    .contains("NOT is_bot" + conditions);
            assertThat(query.parameters()).as(query.sql()).containsSubsequence(raw);
        }
        assertThat(queries.get(0).parameters()).containsExactlyElementsOf(raw);
        final StatsQueries.Query totals = QUERIES.sessionTotals(SITE, "production", range("7d"), filters, built);
        assertThat(totals.sql()).doesNotContain("FROM sessions").contains("AS matches", "AS matched", "AND matched > 0");
        assertThat(totals.parameters()).startsWith("DE' OR 1=1 --", "/docs", SITE.siteId().toString());
        final StatsQueries.Query pages = QUERIES.pages(SITE, "production", range("7d"), PageSort.ENTRIES, 10, 0,
                filters, built);
        assertThat(pages.sql()).doesNotContain("pages_daily")
                .contains("OVER whole AS matched", "WHERE name = 'pageview' AND matched > 0");
        assertThat(pages.parameters()).startsWith("DE' OR 1=1 --", "/docs", SITE.siteId().toString());
        final StatsQueries.Query revenue = QUERIES.revenue(SITE, "production", range("7d"), filters);
        assertThat(revenue.sql()).as("revenue").doesNotContain("DE'").contains("NOT is_bot" + conditions
                + " AND revenue_amount IS NOT NULL LIMIT 1 BY event_id");
        assertThat(revenue.parameters()).as("revenue: the reporting currency, then the range and filters")
                .containsExactlyElementsOf(Stream.concat(Stream.of("EUR"),
                        raw.stream()).toList());
    }

    @Test
    void shouldReadThePagesOfTheBuiltDaysFromTheRollup() {
        // GIVEN the start dates up to 3 days ago built; the 7 days end today
        final StatsRange range = range("7d");
        final RollupWindow.Days built = new RollupWindow.Days(range.from().minusDays(30), range.to().minusDays(3));

        // WHEN
        final StatsQueries.Query pages = QUERIES.pages(SITE, "production", range, PageSort.EXITS, 10, 20,
                Filters.NONE, built);

        // THEN the built days from pages_daily, the last 3 from the raw events, summed per page
        assertThat(pages.sql()).contains("FROM pages_daily WHERE site_id = ? AND environment = ?"
                + " AND local_date BETWEEN ? AND ?", " UNION ALL ", "sum(part_exits) AS exits",
                "GROUP BY page ORDER BY exits DESC, pageviews DESC, page ASC LIMIT ? OFFSET ?");
        assertThat(pages.sql().split(" UNION ALL ")).hasSize(2);
        assertThat(pages.parameters()).startsWith(SITE.siteId().toString(), "production", range.from().toString(),
                range.to().minusDays(3).toString()).endsWith(11, 20L);
    }

    @Test
    void shouldLimitEveryQuery() {
        final String limits = "SETTINGS max_execution_time = 5, timeout_overflow_mode = 'throw', "
                + "max_rows_to_read = 1000000, read_overflow_mode = 'throw', max_memory_usage = 536870912";
        assertThat(QUERIES.aggregate(SITE, "production", range("7d"), Metric.EVENTS, Filters.NONE, null).sql())
                .endsWith(limits);
        assertThat(QUERIES.timeseries(SITE, "production", range("7d"), Interval.DAY, EVENT_TIMESERIES, Filters.NONE,
                null)
                .sql())
                .endsWith(limits);
        assertThat(QUERIES.breakdown(SITE, "production", range("7d"), Dimension.PAGE, 10, 0, Filters.NONE, null).sql())
                .endsWith(limits);
        assertThat(QUERIES.sessionTotals(SITE, "production", range("7d"), Filters.NONE, null).sql()).endsWith(limits);
        assertThat(QUERIES.sessionTimeseries(SITE, "production", range("7d"), Interval.DAY, Filters.NONE, null).sql())
                .endsWith(limits);
        assertThat(QUERIES.events(SITE, "production", range("7d"), 10, 0, Filters.NONE, null).sql()).endsWith(limits);
        assertThat(QUERIES.events(SITE, "production", range("7d"), 10, 0, Filters.NONE,
                new RollupWindow.Days(LocalDate.parse("2026-12-01"), LocalDate.parse("2026-12-15"))).sql())
                .endsWith(limits);
        assertThat(QUERIES.realtime(SITE, "production", Instant.parse("2026-12-17T09:55:00Z"),
                Instant.parse("2026-12-17T10:00:00Z")).sql()).endsWith(limits);
        assertThat(QUERIES.revenue(SITE, "production", range("7d"), Filters.NONE).sql())
                .endsWith(limits + ", join_use_nulls = 1");
        final Instant from = Instant.parse("2026-12-17T09:30:59.999Z");
        final Instant to = Instant.parse("2026-12-17T10:00:00Z");
        assertThat(QUERIES.liveMinutes(SITE, "production", from, to).sql()).endsWith(limits);
        assertThat(QUERIES.livePages(SITE, "production", from, to).sql()).endsWith(limits);
        assertThat(QUERIES.liveSources(SITE, "production", from, to).sql()).endsWith(limits);
    }

    @Test
    void shouldSelectOneColumnPerMetricAndComputeTheAverageFromVisitors() {
        assertThat(QUERIES.aggregate(SITE, "production", range("7d"), Metric.EVENTS, Filters.NONE, null).sql())
                .startsWith(
                "SELECT uniqExactIf(event_id, name = 'pageview') AS pageviews, uniqExact(local_date, visitor_id) "
                        + "AS visitors, uniqExactIf(event_id, name != 'pageview') AS custom_events FROM events");
        assertThat(QUERIES.aggregate(SITE, "production", range("7d"), EnumSet.of(Metric.AVERAGE_DAILY_VISITORS),
                Filters.NONE, null)
                .sql()).startsWith("SELECT uniqExact(local_date, visitor_id) AS visitors FROM events");
    }

    @Test
    void shouldGroupATimeseriesByTheStartOfEachIntervalInTheSitesTimezoneAndReadHoursRaw() {
        // WHEN
        final StatsQueries.Query query = QUERIES.timeseries(SITE, "production", range("7d"), Interval.HOUR,
                EnumSet.of(Metric.PAGEVIEWS), Filters.NONE, new RollupWindow.Days(LocalDate.parse("2026-12-01"),
                        LocalDate.parse("2026-12-15")));

        // THEN
        assertThat(query.sql()).startsWith("SELECT toUnixTimestamp(toStartOfHour(timestamp, ?)) AS start, "
                + "uniqExactIf(event_id, name = 'pageview') AS pageviews FROM events").contains(
                "GROUP BY start ORDER BY start");
        assertThat(query.parameters()).containsExactly("Europe/Berlin", SITE.siteId().toString(), "production",
                "2026-12-11", "2026-12-17");
    }

    @Test
    void shouldReadBuiltDaysFromTheRollupAndTheOthersRaw() {
        // GIVEN: 2026-12-11 to 2026-12-17, of which 2026-12-01 to 2026-12-15 are built
        final RollupWindow.Days built = new RollupWindow.Days(LocalDate.parse("2026-12-01"),
                LocalDate.parse("2026-12-15"));

        // WHEN
        final StatsQueries.Query query = QUERIES.aggregate(SITE, "production", range("7d"),
                EnumSet.of(Metric.PAGEVIEWS, Metric.AVERAGE_DAILY_VISITORS), Filters.NONE, built);

        // THEN: 2026-12-11 to 2026-12-15 from events_daily, the rest of the range from events
        assertThat(query.sql()).startsWith("SELECT sum(pageviews) AS pageviews, sum(visitors) AS visitors FROM "
                + "(SELECT sumIf(events, name = 'pageview') AS pageviews, uniqExactMerge(visitors) AS visitors "
                + "FROM events_daily WHERE site_id = ? AND environment = ? AND local_date BETWEEN ? AND ? "
                + "GROUP BY local_date UNION ALL SELECT uniqExactIf(event_id, name = 'pageview') AS pageviews, "
                + "uniqExact(local_date, visitor_id) AS visitors FROM events WHERE site_id = ? AND environment = ? "
                + "AND local_date BETWEEN ? AND ? AND NOT is_bot AND (local_date < ? OR local_date > ?))");
        assertThat(query.parameters()).containsExactly(SITE.siteId().toString(), "production", "2026-12-11",
                "2026-12-15", SITE.siteId().toString(), "production", "2026-12-11", "2026-12-17", "2026-12-11",
                "2026-12-15");
    }

    @Test
    void shouldGroupDailyPointsOfBothSourcesByTheirStart() {
        // WHEN
        final StatsQueries.Query query = QUERIES.timeseries(SITE, "production", range("7d"), Interval.DAY,
                EnumSet.of(Metric.VISITORS), Filters.NONE, new RollupWindow.Days(LocalDate.parse("2026-12-12"),
                        LocalDate.parse("2026-12-20")));

        // THEN
        assertThat(query.sql()).startsWith("SELECT start, sum(visitors) AS visitors FROM (SELECT "
                + "toUnixTimestamp(toDateTime(local_date, ?)) AS start, uniqExactMerge(visitors) AS visitors FROM "
                + "events_daily").contains("AND (local_date < ? OR local_date > ?) GROUP BY start) GROUP BY start "
                + "ORDER BY start SETTINGS");
        assertThat(query.parameters()).containsExactly("Europe/Berlin", SITE.siteId().toString(), "production",
                "2026-12-12", "2026-12-17", "Europe/Berlin", SITE.siteId().toString(), "production", "2026-12-11",
                "2026-12-17", "2026-12-12", "2026-12-17");
    }

    @Test
    void shouldReadEverythingRawWhenNoDayOfTheRangeIsBuilt() {
        assertThat(QUERIES.aggregate(SITE, "production", range("7d"), Metric.EVENTS, Filters.NONE,
                new RollupWindow.Days(LocalDate.parse("2026-11-01"), LocalDate.parse("2026-12-10"))).sql())
                .doesNotContain("events_daily");
    }

    @Test
    void shouldShowHoursForAtMostSevenDays() {
        assertThatThrownBy(() -> QUERIES.timeseries(SITE, "production", range("30d"), Interval.HOUR,
                EVENT_TIMESERIES, Filters.NONE, null))
                .isInstanceOfSatisfying(ValidationFailedException.class, exception ->
                assertThat(exception.errors()).extracting(FieldError::pointer).containsExactly("#/query/interval"));
        assertThatThrownBy(() -> QUERIES.sessionTimeseries(SITE, "production", range("30d"), Interval.HOUR,
                Filters.NONE, null))
                .isInstanceOfSatisfying(ValidationFailedException.class, exception -> assertThat(exception.errors())
                        .extracting(FieldError::pointer).containsExactly("#/query/interval"));
        assertThat(QUERIES.sessionTimeseries(SITE, "production", range("7d"), Interval.HOUR, Filters.NONE, null).sql())
                .startsWith("SELECT toUnixTimestamp(toStartOfHour(started_at, ?)) AS start");
    }

    @Test
    void shouldLeaveTheVisitMetricsToTheSessionQueries() {
        assertThatThrownBy(() -> QUERIES.aggregate(SITE, "production", range("7d"), Metric.AGGREGATE, Filters.NONE,
                null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> QUERIES.timeseries(SITE, "production", range("7d"), Interval.DAY,
                EnumSet.of(Metric.VISITS), Filters.NONE, null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRefuseAMetricThatIsNotATimeseries() {
        assertThatThrownBy(() -> QUERIES.timeseries(SITE, "production", range("7d"), Interval.DAY,
                EnumSet.of(Metric.AVERAGE_DAILY_VISITORS), Filters.NONE, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, StatsQueries.MAX_BREAKDOWN_ROWS + 1})
    void shouldRefuseAPageOfAnInvalidSize(final int limit) {
        assertThatThrownBy(() -> QUERIES.breakdown(SITE, "production", range("7d"), Dimension.PAGE, limit, 0,
                Filters.NONE, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> QUERIES.events(SITE, "production", range("7d"), limit, 0, Filters.NONE, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRefuseANegativeOffset() {
        assertThatThrownBy(() -> QUERIES.events(SITE, "production", range("7d"), 10, -1, Filters.NONE, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldReadEventsByNameFromRawEventsWithoutBuiltDays() {
        // WHEN
        final StatsQueries.Query query = QUERIES.events(SITE, "production", range("7d"), 10, 20, Filters.NONE, null);

        // THEN
        assertThat(query.sql()).doesNotContain("events_daily").contains("AND name != 'pageview' GROUP BY name",
                "ORDER BY custom_events DESC, visitors DESC, name ASC LIMIT ? OFFSET ?");
        assertThat(query.parameters()).containsExactly(SITE.siteId().toString(), "production", "2026-12-11",
                "2026-12-17", 11, 20L);
    }

    @Test
    void shouldReadEventsByNameOfBuiltDaysFromTheRollup() {
        // GIVEN: 2026-12-01 to 12-15 are built; the range is 12-11 to 12-17
        final RollupWindow.Days built = new RollupWindow.Days(LocalDate.parse("2026-12-01"),
                LocalDate.parse("2026-12-15"));

        // WHEN
        final StatsQueries.Query query = QUERIES.events(SITE, "production", range("7d"), 10, 0, Filters.NONE, built);

        // THEN
        assertThat(query.sql()).contains("FROM events_daily", "GROUP BY local_date, name UNION ALL",
                "AND (local_date < ? OR local_date > ?) GROUP BY name) GROUP BY name");
        assertThat(query.parameters()).containsExactly(SITE.siteId().toString(), "production", "2026-12-11",
                "2026-12-15", SITE.siteId().toString(), "production", "2026-12-11", "2026-12-17", "2026-12-11",
                "2026-12-15", 11, 0L);
    }

    @Test
    void shouldCountVisitorsNowBetweenTwoInstantsOnTheirLocalDates() {
        // WHEN: 23:58 to 00:03 in Berlin
        final StatsQueries.Query query = QUERIES.realtime(SITE, "production", Instant.parse("2026-12-16T22:58:00Z"),
                Instant.parse("2026-12-16T23:03:00.250Z"));

        // THEN
        assertThat(query.sql()).contains("uniqExact(visitor_id)", "NOT is_bot", "timestamp > ? AND timestamp <= ?");
        assertThat(query.parameters()).containsExactly(SITE.siteId().toString(), "production", "2026-12-16",
                "2026-12-17", "2026-12-16 22:58:00.000", "2026-12-16 23:03:00.250");
    }

    @Test
    void shouldBindTheLiveWindowAndItsLocalDates() {
        // GIVEN: 23:30 to 00:00:30 in Berlin, and an environment that would break out of a string literal
        final String environment = "prod' OR 1=1 --";
        final Instant from = Instant.parse("2026-12-16T22:30:59.999Z");
        final Instant to = Instant.parse("2026-12-16T23:00:30Z");

        // WHEN
        final List<StatsQueries.Query> queries = List.of(QUERIES.liveMinutes(SITE, environment, from, to),
                QUERIES.livePages(SITE, environment, from, to), QUERIES.liveSources(SITE, environment, from, to));

        // THEN
        for (final StatsQueries.Query query : queries) {
            assertThat(query.sql()).as(query.sql()).doesNotContain(environment)
                    .contains("NOT is_bot", "timestamp > ? AND timestamp <= ?");
            assertThat(query.parameters()).as(query.sql()).containsExactly(SITE.siteId().toString(), environment,
                    "2026-12-16", "2026-12-17", "2026-12-16 22:30:59.999", "2026-12-16 23:00:30.000");
        }
        assertThat(queries.get(1).sql()).as("pages").contains("name = 'pageview'", "LIMIT 10");
        assertThat(queries.get(2).sql()).as("sources").contains(Dimension.SOURCE.expression(), "LIMIT 10");
        assertThatThrownBy(() -> QUERIES.livePages(SITE, "production", to, to)).as("empty window")
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRefuseAnEmptyRealtimeWindow() {
        final Instant now = Instant.parse("2026-12-17T10:00:00Z");
        assertThatThrownBy(() -> QUERIES.realtime(SITE, "production", now, now))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldReadMetricNames() {
        assertThat(Metric.parse(null, Metric.AGGREGATE)).isEqualTo(Metric.AGGREGATE);
        assertThat(Metric.parse("visitors,pageviews", Metric.AGGREGATE))
                .containsExactly(Metric.PAGEVIEWS, Metric.VISITORS);
        assertThat(Metric.parse("average_daily_visitors", Metric.AGGREGATE))
                .containsExactly(Metric.AVERAGE_DAILY_VISITORS);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "sessions", "Visitors", "visitors,", "pageviews; DROP TABLE events",
        "average_daily_visitors", "visit_duration", "views_per_visit"})
    void shouldRefuseAnUnknownOrUnofferedMetric(final String names) {
        assertThatThrownBy(() -> Metric.parse(names, Metric.TIMESERIES))
                .isInstanceOfSatisfying(ValidationFailedException.class, exception -> assertThat(exception.errors())
                        .extracting(FieldError::pointer, FieldError::code)
                        .containsExactly(tuple("#/query/metrics", "invalid_format")));
    }

    @Test
    void shouldReadDimensionAndIntervalNames() {
        assertThat(Dimension.parse("os")).isEqualTo(Dimension.OS);
        assertThat(Dimension.parse("page")).isEqualTo(Dimension.PAGE);
        assertThat(Interval.parse(null)).isEqualTo(Interval.DAY);
        assertThat(Interval.parse("hour")).isEqualTo(Interval.HOUR);
    }

    @ParameterizedTest
    @ValueSource(strings = {"pathname", "PAGE", "page ", "country_code"})
    void shouldRefuseAnUnknownDimension(final String name) {
        assertThatThrownBy(() -> Dimension.parse(name)).isInstanceOf(ValidationFailedException.class);
    }

    @Test
    void shouldReadThePageSortWithEntriesAsTheDefault() {
        assertThat(PageSort.parse(null)).isEqualTo(PageSort.ENTRIES);
        assertThat(PageSort.parse("exits")).isEqualTo(PageSort.EXITS);
        assertThat(PageSort.parse("pageviews")).isEqualTo(PageSort.PAGEVIEWS);
        assertThatThrownBy(() -> PageSort.parse("EXITS")).isInstanceOfSatisfying(ValidationFailedException.class,
                exception -> assertThat(exception.errors()).extracting(FieldError::pointer, FieldError::code)
                        .containsExactly(tuple("#/query/sort", "invalid_format")));
    }

    @Test
    void shouldRequireADimensionAndRefuseAnUnknownInterval() {
        assertThatThrownBy(() -> Dimension.parse(null)).isInstanceOfSatisfying(ValidationFailedException.class,
                exception -> assertThat(exception.errors()).extracting(FieldError::code).containsExactly("required"));
        assertThatThrownBy(() -> Interval.parse("week")).isInstanceOf(ValidationFailedException.class);
    }

    @Test
    void shouldRefuseLimitsBelowOneSecondOrNotPositive() {
        assertThatThrownBy(() -> new StatsProperties(Duration.ofMillis(500), 1, DataSize.ofBytes(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new StatsProperties(Duration.ofSeconds(1), 0, DataSize.ofBytes(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new StatsProperties(Duration.ofSeconds(1), 1, DataSize.ofBytes(0)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
