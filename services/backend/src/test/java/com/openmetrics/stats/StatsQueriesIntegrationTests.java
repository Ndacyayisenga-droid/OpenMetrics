package com.openmetrics.stats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.ClickHouse;
import com.openmetrics.sites.SiteAccess.ReadableSite;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.util.unit.DataSize;

/**
 * {@link StatsQueries} run by {@link StatsRepository} against ClickHouse in Testcontainers, on the raw events of
 * {@link StatsDataset}. The same numbers from the rollup: DailyRollupIntegrationTests.
 */
@SpringBootTest
class StatsQueriesIntegrationTests extends AbstractIntegrationTest {

    private static final ZoneId BERLIN = StatsDataset.BERLIN;

    @Autowired
    @ClickHouse
    private DataSource clickHouse;

    @Autowired
    private StatsProperties limits;

    private StatsRepository stats;

    private ReadableSite site;

    private LocalDate first;

    private LocalDate second;

    private StatsRange range;

    @BeforeEach
    void insertEvents() {
        stats = StatsDataset.raw(clickHouse, limits);
        final LocalDate today = LocalDate.now(BERLIN);
        first = today.minusDays(2);
        second = today.minusDays(1);
        range = StatsRange.resolve("custom", first.toString(), second.toString(), BERLIN, Clock.systemUTC());
        site = StatsDataset.insert(clickHouse, first, second);
    }

    @Test
    void shouldTotalTheRange() {
        // WHEN
        final Map<Metric, @Nullable Number> totals = stats.aggregate(site, "production", range, Metric.EVENTS);

        // THEN: visitor 1 on both days and visitor 2 on the second; the duplicate signup counts once
        assertThat(totals).containsExactly(Map.entry(Metric.PAGEVIEWS, 4L), Map.entry(Metric.VISITORS, 3L),
                Map.entry(Metric.AVERAGE_DAILY_VISITORS, new BigDecimal("1.5")), Map.entry(Metric.CUSTOM_EVENTS, 1L));
    }

    @Test
    void shouldComputeOnlyTheMetricsAskedFor() {
        assertThat(stats.aggregate(site, "production", range, EnumSet.of(Metric.AVERAGE_DAILY_VISITORS)))
                .containsExactly(Map.entry(Metric.AVERAGE_DAILY_VISITORS, new BigDecimal("1.5")));
    }

    @Test
    void shouldCountEachDayFromItsLocalMidnight() {
        // WHEN
        final List<StatsRepository.Point> points = stats.timeseries(site, "production", range, Interval.DAY,
                EnumSet.of(Metric.PAGEVIEWS, Metric.VISITORS, Metric.CUSTOM_EVENTS));

        // THEN
        assertThat(points).extracting(StatsRepository.Point::start, StatsRepository.Point::values).containsExactly(
                tuple(first.atStartOfDay(BERLIN).toInstant(),
                        Map.of(Metric.PAGEVIEWS, 2L, Metric.VISITORS, 1L, Metric.CUSTOM_EVENTS, 0L)),
                tuple(second.atStartOfDay(BERLIN).toInstant(),
                        Map.of(Metric.PAGEVIEWS, 2L, Metric.VISITORS, 2L, Metric.CUSTOM_EVENTS, 1L)));
    }

    @Test
    void shouldCountEachHourOfTheSitesLocalTime() {
        // WHEN
        final List<StatsRepository.Point> points = stats.timeseries(site, "production", range, Interval.HOUR,
                EnumSet.of(Metric.VISITORS, Metric.CUSTOM_EVENTS));

        // THEN
        assertThat(points).extracting(StatsRepository.Point::start, StatsRepository.Point::values).containsExactly(
                tuple(hour(first, 20), Map.of(Metric.VISITORS, 1L, Metric.CUSTOM_EVENTS, 0L)),
                tuple(hour(first, 23), Map.of(Metric.VISITORS, 1L, Metric.CUSTOM_EVENTS, 0L)),
                tuple(hour(second, 9), Map.of(Metric.VISITORS, 2L, Metric.CUSTOM_EVENTS, 0L)),
                tuple(hour(second, 14), Map.of(Metric.VISITORS, 1L, Metric.CUSTOM_EVENTS, 1L)));
    }

    private static Instant hour(final LocalDate date, final int hour) {
        return date.atTime(hour, 0).atZone(BERLIN).toInstant();
    }

    @Test
    void shouldBreakDownPageviewsByEachDimension() {
        assertThat(rows(Dimension.PAGE)).containsExactly(row("/", 2, 2), row("/pricing", 2, 2));
        // The site's own host is no referrer.
        assertThat(rows(Dimension.REFERRER)).containsExactly(row("google.com", 2, 2), row(null, 2, 2));
        assertThat(rows(Dimension.SOURCE)).containsExactly(row(null, 2, 2), row("google.com", 1, 1),
                row("newsletter", 1, 1));
        assertThat(rows(Dimension.COUNTRY)).containsExactly(row("DE", 2, 3), row(null, 1, 1));
        assertThat(rows(Dimension.DEVICE)).containsExactly(row("desktop", 2, 3), row("mobile", 1, 1));
        assertThat(rows(Dimension.BROWSER)).containsExactly(row("Firefox", 2, 3), row("Safari", 1, 1));
        assertThat(rows(Dimension.OS)).containsExactly(row("Linux", 2, 3), row("iOS", 1, 1));
    }

    private List<StatsRepository.Row> rows(final Dimension dimension) {
        return stats.breakdown(site, "production", range, dimension, StatsQueries.MAX_BREAKDOWN_ROWS, 0).rows();
    }

    private static StatsRepository.Row row(final String value, final long visitors, final long pageviews) {
        return new StatsRepository.Row(value, visitors, pageviews);
    }

    @Test
    void shouldNameRegionsAndCitiesWithTheirCountry() {
        // GIVEN: a site whose pageviews are each by another visitor, with locations as a city database gives them
        final ReadableSite located = new ReadableSite(UUID.randomUUID(), UUID.randomUUID(), BERLIN.getId(), "EUR");
        final JdbcTemplate jdbc = new JdbcTemplate(clickHouse);
        located(jdbc, located, 1, "DE", "Bavaria", "Munich");
        located(jdbc, located, 2, "DE", "Bavaria", "Munich");
        located(jdbc, located, 3, "DE", "Bavaria", "Augsburg");
        located(jdbc, located, 4, "US", "Georgia", "Augusta");
        located(jdbc, located, 5, "JP", "", "Tokyo");
        located(jdbc, located, 6, "CN", "", "");
        // A name without a country is not shown, as it could be anywhere.
        located(jdbc, located, 7, "", "Georgia", "Tbilisi");

        // WHEN
        final List<StatsRepository.Row> regions = stats.breakdown(located, "production", range, Dimension.REGION,
                StatsQueries.MAX_BREAKDOWN_ROWS, 0).rows();
        final List<StatsRepository.Row> cities = stats.breakdown(located, "production", range, Dimension.CITY,
                StatsQueries.MAX_BREAKDOWN_ROWS, 0).rows();

        // THEN: Georgia in the US is not Georgia the country; a city without a region keeps its country
        assertThat(regions).containsExactly(row("Bavaria, DE", 3, 3), row(null, 3, 3), row("Georgia, US", 1, 1));
        assertThat(cities).containsExactly(row("Munich, Bavaria, DE", 2, 2), row(null, 2, 2),
                row("Augsburg, Bavaria, DE", 1, 1), row("Augusta, Georgia, US", 1, 1), row("Tokyo, JP", 1, 1));
    }

    private void located(final JdbcTemplate jdbc, final ReadableSite located, final long visitor, final String country,
            final String region, final String city) {
        final String at = second.atTime(12, 0).atZone(BERLIN).withZoneSameInstant(ZoneOffset.UTC)
                .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        jdbc.update("""
                INSERT INTO events (site_id, environment, local_date, timestamp, received_at, event_id, name,
                    visitor_id, hostname, pathname, country_code, region, city, validation_status, ingest_version)
                VALUES (?, 'production', ?, ?, ?, ?, 'pageview', ?, 'shop.example.com', '/', ?, ?, ?,
                    'unvalidated', 'test')
                """, located.siteId().toString(), second.toString(), at, at, UUID.randomUUID().toString(),
                visitor, country, region, city);
    }

    @Test
    void shouldAverageTheDeepestScrollDepthOfEachVisitOfAPage() {
        // GIVEN: visitor 1 views /a (scrolls to 50), /b (25) and /a again (100); visitor 2 views /a without
        // scrolling; visitor 3 views /c without scrolling; visitor 4 views /b and sends a depth over 100 itself
        final ReadableSite scrolled = new ReadableSite(UUID.randomUUID(), UUID.randomUUID(), BERLIN.getId(), "EUR");
        final JdbcTemplate jdbc = new JdbcTemplate(clickHouse);
        scrolling(jdbc, scrolled, 1, "12:00", "pageview", "/a", null);
        scrolling(jdbc, scrolled, 1, "12:01", "scroll_depth", "/a", 50);
        scrolling(jdbc, scrolled, 1, "12:02", "pageview", "/b", null);
        scrolling(jdbc, scrolled, 1, "12:03", "scroll_depth", "/b", 25);
        scrolling(jdbc, scrolled, 1, "12:04", "pageview", "/a", null);
        scrolling(jdbc, scrolled, 1, "12:05", "scroll_depth", "/a", 100);
        scrolling(jdbc, scrolled, 2, "12:00", "pageview", "/a", null);
        scrolling(jdbc, scrolled, 3, "12:00", "pageview", "/c", null);
        scrolling(jdbc, scrolled, 4, "12:00", "pageview", "/b", null);
        scrolling(jdbc, scrolled, 4, "12:01", "scroll_depth", "/b", 500);

        // WHEN
        final List<StatsRepository.PageRow> pages = stats.pages(scrolled, "production", range, PageSort.PAGEVIEWS, 10,
                0).rows();

        // THEN: /a counts visitor 1 once at 100 and visitor 2 at 0; /b is (25 + 100) / 2; /c has no scroll data
        assertThat(pages).extracting(StatsRepository.PageRow::page, StatsRepository.PageRow::pageviews,
                StatsRepository.PageRow::pageVisits, StatsRepository.PageRow::scrollDepth).containsExactly(
                tuple("/a", 3L, 2L, Optional.of(50)), tuple("/b", 2L, 2L, Optional.of(63)),
                tuple("/c", 1L, 1L, Optional.empty()));
    }

    /** An event of a visitor at a local time on the second date, with a {@code depth} property if given. */
    private void scrolling(final JdbcTemplate jdbc, final ReadableSite scrolled, final long visitor, final String time,
            final String name, final String path, final @Nullable Integer depth) {
        final String at = second.atTime(LocalTime.parse(time)).atZone(BERLIN).withZoneSameInstant(ZoneOffset.UTC)
                .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        jdbc.update("""
                INSERT INTO events (site_id, environment, local_date, timestamp, received_at, event_id, name,
                    visitor_id, hostname, pathname, props_number, validation_status, ingest_version)
                VALUES (?, 'production', ?, ?, ?, ?, ?, ?, 'shop.example.com', ?,
                    if(? = 1, map('depth', toFloat64(?)), map()), 'unvalidated', 'test')
                """, scrolled.siteId().toString(), second.toString(), at, at, UUID.randomUUID().toString(), name,
                visitor, path, depth == null ? 0 : 1, depth == null ? 0 : depth);
    }

    @Test
    void shouldCountOnlyTheEventsThatMatchEachOperator() {
        // Visitor 1 (DE): /pricing and / on the first date, / on the second; visitor 2 (no country): /pricing and a
        // signup on / on the second date.
        assertThat(filtered("country:is:DE")).containsExactly(3L, 2L, 0L);
        // An event without a country is not DE.
        assertThat(filtered("country:is_not:DE")).containsExactly(1L, 1L, 1L);
        assertThat(filtered("page:contains:PRIC")).containsExactly(2L, 2L, 0L);
        assertThat(filtered("page:does_not_contain:pric")).containsExactly(2L, 3L, 1L);
        assertThat(filtered("country:is:DE", "page:is:/")).containsExactly(2L, 2L, 0L);
        assertThat(filtered("source:is:newsletter")).containsExactly(1L, 1L, 0L);
    }

    @Test
    void shouldMatchNothingWithValuesThatWouldChangeTheQuery() {
        for (final String value : List.of("DE' OR '1'='1", "DE') OR (1=1", "%", "_", "DE\\' OR 1=1 --")) {
            assertThat(filtered("country:is:" + value)).as(value).containsExactly(0L, 0L, 0L);
            assertThat(filtered("page:contains:" + value)).as(value).containsExactly(0L, 0L, 0L);
        }
        assertThat(filtered("country:is_not:DE' OR '1'='1")).as("is not").containsExactly(4L, 3L, 1L);
    }

    @Test
    void shouldCountTheVisitsWithAMatchingEventWhole() {
        // GIVEN: visitor 1's three visits of one pageview each; visitor 2's pageview, then a signup 4 hours later
        final StatsRepository.SessionTotals all = stats.sessionTotals(site, "production", range);

        // WHEN
        final StatsRepository.SessionTotals german = stats.sessionTotals(site, "production", range,
                Filters.parse(List.of("country:is:DE")));
        final StatsRepository.SessionTotals pricing = stats.sessionTotals(site, "production", range,
                Filters.parse(List.of("page:is:/pricing")));

        // THEN
        assertThat(all.visits()).isEqualTo(5);
        assertThat(german).isEqualTo(new StatsRepository.SessionTotals(3, 3, 3, 0, 0));
        assertThat(pricing).isEqualTo(new StatsRepository.SessionTotals(2, 2, 2, 0, 0));
        assertThat(stats.pages(site, "production", range, PageSort.ENTRIES, 10, 0,
                Filters.parse(List.of("country:is:DE"))).rows())
                .extracting(StatsRepository.PageRow::page, StatsRepository.PageRow::entries)
                .containsExactly(tuple("/", 2L), tuple("/pricing", 1L));
        assertThat(stats.timeseries(site, "production", range, Interval.DAY, EnumSet.of(Metric.VISITS),
                Filters.parse(List.of("page:is:/pricing"))))
                .extracting(point -> point.values().get(Metric.VISITS)).containsExactly(1L, 1L);
    }

    /** Pageviews, visitors and custom events with the filters. */
    private List<Number> filtered(final String... filters) {
        final Map<Metric, @Nullable Number> totals = stats.aggregate(site, "production", range,
                EnumSet.of(Metric.PAGEVIEWS, Metric.VISITORS, Metric.CUSTOM_EVENTS), Filters.parse(List.of(filters)));
        return Arrays.asList(totals.get(Metric.PAGEVIEWS), totals.get(Metric.VISITORS),
                totals.get(Metric.CUSTOM_EVENTS));
    }

    @Test
    void shouldReturnOnePageOfABreakdown() {
        assertThat(stats.breakdown(site, "production", range, Dimension.PAGE, 1, 0))
                .isEqualTo(new StatsRepository.Page<>(List.of(row("/", 2, 2)), true));
        assertThat(stats.breakdown(site, "production", range, Dimension.PAGE, 1, 1))
                .isEqualTo(new StatsRepository.Page<>(List.of(row("/pricing", 2, 2)), false));
    }

    @Test
    void shouldCountCustomEventsByName() {
        // GIVEN: besides the dataset's signup (stored twice), a click by visitor 1 on both days and by visitor 2
        final JdbcTemplate jdbc = new JdbcTemplate(clickHouse);
        event(jdbc, 1, first, "click");
        event(jdbc, 1, second, "click");
        event(jdbc, 2, second, "click");
        event(jdbc, 3, second, "a_bot_click", true);

        // WHEN
        final StatsRepository.Page<StatsRepository.EventRow> page = stats.events(site, "production", range,
                StatsQueries.MAX_BREAKDOWN_ROWS, 0);

        // THEN: no pageview row, no bot, visitors summed over days
        assertThat(page).isEqualTo(new StatsRepository.Page<>(List.of(new StatsRepository.EventRow("click", 3, 3),
                new StatsRepository.EventRow("signup", 1, 1)), false));
        assertThat(stats.events(site, "production", range, 1, 1))
                .isEqualTo(new StatsRepository.Page<>(List.of(new StatsRepository.EventRow("signup", 1, 1)), false));
    }

    @Test
    void shouldCountVisitorsWithAnEventInTheWindow() {
        // GIVEN: events received 1 and 4 minutes ago by visitor 7, 2 minutes ago by visitor 8, 6 minutes ago by
        // visitor 9, and 1 minute ago by a bot
        final JdbcTemplate jdbc = new JdbcTemplate(clickHouse);
        final Instant now = Instant.now();
        recent(jdbc, 7, now.minusSeconds(60), false);
        recent(jdbc, 7, now.minusSeconds(240), false);
        recent(jdbc, 8, now.minusSeconds(120), false);
        recent(jdbc, 9, now.minusSeconds(360), false);
        recent(jdbc, 10, now.minusSeconds(60), true);

        // WHEN
        final long visitors = stats.realtime(site, "production", now.minusSeconds(300), now);

        // THEN
        assertThat(visitors).isEqualTo(2);
        assertThat(stats.realtime(site, "staging", now.minusSeconds(300), now)).isZero();
    }

    @Test
    void shouldReportTheLiveActivityPerMinutePageAndSource() {
        // GIVEN: the 30 minutes from 10:00 to 10:29:59 UTC, with a pageview at the first instant, a retried
        // pageview, a custom event at the last instant, a bot and a pageview just before the window
        final JdbcTemplate jdbc = new JdbcTemplate(clickHouse);
        final UUID retried = UUID.randomUUID();
        live(jdbc, 1, "10:00:00", "pageview", "/", "google.com", "", false, UUID.randomUUID());
        live(jdbc, 1, "10:05:10", "pageview", "/pricing", "google.com", "", false, retried);
        live(jdbc, 1, "10:05:10", "pageview", "/pricing", "google.com", "", false, retried);
        live(jdbc, 2, "10:05:40", "pageview", "/", "", "", false, UUID.randomUUID());
        live(jdbc, 3, "10:29:00", "pageview", "/blog", "", "newsletter", false, UUID.randomUUID());
        // A custom event without a referrer at the window's last instant: a visitor of its minute, no source
        live(jdbc, 6, "10:29:59", "signup", "/", "", "", false, UUID.randomUUID());
        live(jdbc, 4, "10:10:00", "pageview", "/", "", "", true, UUID.randomUUID());
        live(jdbc, 5, "09:59:00", "pageview", "/old", "bing.com", "", false, UUID.randomUUID());
        final Instant from = Instant.parse("2026-12-17T09:59:59.999Z");
        final Instant to = Instant.parse("2026-12-17T10:29:59Z");

        // WHEN
        final List<StatsRepository.LiveMinute> minutes = stats.liveMinutes(site, "production", from, to);
        final List<StatsRepository.Row> pages = stats.livePages(site, "production", from, to);
        final List<StatsRepository.Row> sources = stats.liveSources(site, "production", from, to);

        // THEN
        assertThat(minutes).as("minutes with events").containsExactly(
                new StatsRepository.LiveMinute(Instant.parse("2026-12-17T10:00:00Z"), 1, 1),
                new StatsRepository.LiveMinute(Instant.parse("2026-12-17T10:05:00Z"), 2, 2),
                new StatsRepository.LiveMinute(Instant.parse("2026-12-17T10:29:00Z"), 1, 2));
        assertThat(pages).as("pages by visitors, then pageviews, then name").containsExactly(
                new StatsRepository.Row("/", 2, 2), new StatsRepository.Row("/blog", 1, 1),
                new StatsRepository.Row("/pricing", 1, 1));
        assertThat(sources).as("sources of pageviews by visitors, direct first among equals, then name")
                .containsExactly(new StatsRepository.Row(null, 1, 0), new StatsRepository.Row("google.com", 1, 0),
                        new StatsRepository.Row("newsletter", 1, 0));
        assertThat(stats.livePages(site, "staging", from, to)).as("another environment").isEmpty();
    }

    @Test
    void shouldReportOnlyTheMatchingEventsOfTheLiveActivity() {
        // GIVEN: pageviews of / and /pricing from Google, and a pageview of / and a signup on / from no referrer
        final JdbcTemplate jdbc = new JdbcTemplate(clickHouse);
        live(jdbc, 1, "10:01:00", "pageview", "/", "google.com", "", false, UUID.randomUUID());
        live(jdbc, 1, "10:02:00", "pageview", "/pricing", "google.com", "", false, UUID.randomUUID());
        live(jdbc, 2, "10:03:00", "pageview", "/", "", "", false, UUID.randomUUID());
        live(jdbc, 3, "10:03:30", "signup", "/", "", "", false, UUID.randomUUID());
        final Instant from = Instant.parse("2026-12-17T10:00:00Z");
        final Instant to = Instant.parse("2026-12-17T10:05:00Z");
        final Filters google = Filters.parse(List.of("source:is:google.com"));
        final Filters home = Filters.parse(List.of("page:is:/"));

        // WHEN / THEN: only the matching events count, as in the breakdowns
        assertThat(stats.realtime(site, "production", from, to, google)).as("visitors from Google").isEqualTo(1);
        assertThat(stats.realtime(site, "production", from, to, home)).as("visitors on /").isEqualTo(3);
        assertThat(stats.livePages(site, "production", from, to, google)).as("pages from Google").containsExactly(
                new StatsRepository.Row("/", 1, 1), new StatsRepository.Row("/pricing", 1, 1));
        assertThat(stats.liveSources(site, "production", from, to, home)).as("sources of /").containsExactly(
                new StatsRepository.Row(null, 1, 0), new StatsRepository.Row("google.com", 1, 0));
        assertThat(stats.liveMinutes(site, "production", from, to, home)).as("minutes on /").containsExactly(
                new StatsRepository.LiveMinute(Instant.parse("2026-12-17T10:01:00Z"), 1, 1),
                new StatsRepository.LiveMinute(Instant.parse("2026-12-17T10:03:00Z"), 1, 2));
    }

    @Test
    void shouldListAtMostTenLivePagesAndSources() {
        // GIVEN: twelve pages from twelve sources
        final JdbcTemplate jdbc = new JdbcTemplate(clickHouse);
        for (int index = 0; index < 12; index++) {
            live(jdbc, 100 + index, "10:00:00", "pageview", "/page-" + index, "site-" + index + ".example", "",
                    false, UUID.randomUUID());
        }
        final Instant from = Instant.parse("2026-12-17T09:59:59.999Z");
        final Instant to = Instant.parse("2026-12-17T10:29:59Z");

        // THEN
        assertThat(stats.livePages(site, "production", from, to)).as("pages").hasSize(StatsQueries.LIVE_ROWS);
        assertThat(stats.liveSources(site, "production", from, to)).as("sources").hasSize(StatsQueries.LIVE_ROWS);
    }

    /** An event on 2026-12-17 at a UTC time. */
    private void live(final JdbcTemplate jdbc, final long visitor, final String utcTime, final String name,
            final String path, final String referrer, final String utmSource, final boolean bot, final UUID eventId) {
        final LocalDateTime local = LocalDateTime.ofInstant(Instant.parse("2026-12-17T" + utcTime + "Z"), BERLIN);
        StatsDataset.insert(jdbc, site.siteId(), "production", visitor, local.toLocalDate(),
                local.toLocalTime().toString(), name, path, referrer, utmSource, "", "desktop", "Firefox", "Linux",
                bot, eventId);
    }

    private void event(final JdbcTemplate jdbc, final long visitor, final LocalDate date, final String name) {
        event(jdbc, visitor, date, name, false);
    }

    private void event(final JdbcTemplate jdbc, final long visitor, final LocalDate date, final String name,
            final boolean bot) {
        StatsDataset.insert(jdbc, site.siteId(), "production", visitor, date, "12:00", name, "/", "", "", "",
                "desktop", "Firefox", "Linux", bot, UUID.randomUUID());
    }

    private void recent(final JdbcTemplate jdbc, final long visitor, final Instant at, final boolean bot) {
        final LocalDateTime local = LocalDateTime.ofInstant(at, BERLIN);
        StatsDataset.insert(jdbc, site.siteId(), "production", visitor, local.toLocalDate(),
                local.toLocalTime().toString(), "pageview", "/", "", "", "", "desktop", "Firefox", "Linux", bot,
                UUID.randomUUID());
    }

    @Test
    void shouldBindValuesSoTheyCannotChangeTheQuery() {
        // GIVEN: an environment name that would widen the filter if it were part of the SQL text
        final String injection = "production' OR site_id != '' OR '1' = '1";

        // WHEN / THEN
        assertThat(stats.aggregate(site, injection, range, EnumSet.of(Metric.PAGEVIEWS)))
                .containsExactly(Map.entry(Metric.PAGEVIEWS, 0L));
    }

    @Test
    void shouldRefuseAQueryOverTheRowLimit() {
        // GIVEN
        final StatsRepository limited = StatsDataset.raw(clickHouse,
                new StatsProperties(Duration.ofSeconds(5), 1, DataSize.ofGigabytes(1)));

        // WHEN / THEN
        assertThatThrownBy(() -> limited.aggregate(site, "production", range, Metric.AGGREGATE))
                .isInstanceOf(QueryTooExpensiveException.class);
    }
}
