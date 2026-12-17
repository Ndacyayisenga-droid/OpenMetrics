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
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.util.unit.DataSize;

/** The SQL of {@link StatsQueries} and the allow-lists of names. Running it: StatsQueriesIntegrationTests. */
class StatsQueriesTests {

    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

    private static final ReadableSite SITE = new ReadableSite(UUID.randomUUID(),
            UUID.fromString("0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01"), BERLIN.getId());

    private static final StatsQueries QUERIES = new StatsQueries(
            new StatsProperties(Duration.ofSeconds(5), 1_000_000, DataSize.ofMegabytes(512)));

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
                20);

        // THEN
        assertThat(query.sql()).doesNotContain(environment, SITE.siteId().toString(), "2026-12-11", "2026-12-17")
                .contains("site_id = ? AND environment = ? AND local_date BETWEEN ? AND ? AND NOT is_bot",
                        "AND name = 'pageview'", Dimension.REFERRER.expression(), "LIMIT ? OFFSET ?");
        assertThat(query.parameters()).containsExactly(SITE.siteId().toString(), environment, "2026-12-11",
                "2026-12-17", 10, 20L);
    }

    @Test
    void shouldLimitEveryQuery() {
        final String limits = "SETTINGS max_execution_time = 5, timeout_overflow_mode = 'throw', "
                + "max_rows_to_read = 1000000, read_overflow_mode = 'throw', max_memory_usage = 536870912";
        assertThat(QUERIES.aggregate(SITE, "production", range("7d"), Metric.AGGREGATE).sql()).endsWith(limits);
        assertThat(QUERIES.timeseries(SITE, "production", range("7d"), Interval.DAY, Metric.TIMESERIES).sql())
                .endsWith(limits);
        assertThat(QUERIES.breakdown(SITE, "production", range("7d"), Dimension.PAGE, 10, 0).sql()).endsWith(limits);
    }

    @Test
    void shouldSelectOneColumnPerMetricAndComputeTheAverageFromVisitors() {
        assertThat(QUERIES.aggregate(SITE, "production", range("7d"), Metric.AGGREGATE).sql()).startsWith(
                "SELECT uniqExactIf(event_id, name = 'pageview') AS pageviews, uniqExact(local_date, visitor_id) "
                        + "AS visitors, uniqExactIf(event_id, name != 'pageview') AS custom_events FROM events");
        assertThat(QUERIES.aggregate(SITE, "production", range("7d"), EnumSet.of(Metric.AVERAGE_DAILY_VISITORS))
                .sql()).startsWith("SELECT uniqExact(local_date, visitor_id) AS visitors FROM events");
    }

    @Test
    void shouldGroupATimeseriesByTheStartOfEachIntervalInTheSitesTimezone() {
        // WHEN
        final StatsQueries.Query query = QUERIES.timeseries(SITE, "production", range("7d"), Interval.HOUR,
                EnumSet.of(Metric.PAGEVIEWS));

        // THEN
        assertThat(query.sql()).startsWith("SELECT toUnixTimestamp(toStartOfHour(timestamp, ?)) AS start, "
                + "uniqExactIf(event_id, name = 'pageview') AS pageviews FROM events").contains(
                "GROUP BY start ORDER BY start");
        assertThat(query.parameters()).containsExactly("Europe/Berlin", SITE.siteId().toString(), "production",
                "2026-12-11", "2026-12-17");
    }

    @Test
    void shouldShowHoursForAtMostSevenDays() {
        assertThatThrownBy(() -> QUERIES.timeseries(SITE, "production", range("30d"), Interval.HOUR,
                Metric.TIMESERIES)).isInstanceOfSatisfying(ValidationFailedException.class, exception ->
                assertThat(exception.errors()).extracting(FieldError::pointer).containsExactly("#/query/interval"));
    }

    @Test
    void shouldRefuseAMetricThatIsNotATimeseries() {
        assertThatThrownBy(() -> QUERIES.timeseries(SITE, "production", range("7d"), Interval.DAY,
                EnumSet.of(Metric.AVERAGE_DAILY_VISITORS))).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, StatsQueries.MAX_BREAKDOWN_ROWS + 1})
    void shouldRefuseABreakdownPageOfAnInvalidSize(final int limit) {
        assertThatThrownBy(() -> QUERIES.breakdown(SITE, "production", range("7d"), Dimension.PAGE, limit, 0))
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
        "average_daily_visitors"})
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
