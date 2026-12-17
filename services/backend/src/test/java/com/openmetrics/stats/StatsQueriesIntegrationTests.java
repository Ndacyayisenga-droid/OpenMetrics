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
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.util.unit.DataSize;

/**
 * {@link StatsQueries} run by {@link StatsRepository} against ClickHouse in Testcontainers, on a small dataset whose
 * numbers are known: one visitor on two days, duplicate events, a bot, another environment, another site and a day
 * outside the range, in Europe/Berlin.
 */
@SpringBootTest
class StatsQueriesIntegrationTests extends AbstractIntegrationTest {

    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

    private static final DateTimeFormatter UTC = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")
            .withZone(ZoneOffset.UTC);

    @Autowired
    @ClickHouse
    private DataSource clickHouse;

    @Autowired
    private StatsRepository stats;

    private ReadableSite site;

    private LocalDate first;

    private LocalDate second;

    private StatsRange range;

    @BeforeEach
    void insertEvents() {
        site = new ReadableSite(UUID.randomUUID(), UUID.randomUUID(), BERLIN.getId());
        final LocalDate today = LocalDate.now(BERLIN);
        first = today.minusDays(2);
        second = today.minusDays(1);
        range = StatsRange.resolve("custom", first.toString(), second.toString(), BERLIN, Clock.systemUTC());
        final UUID signup = UUID.randomUUID();
        // visitor, date, local time, name, path, referrer, utm_source, country, device, browser, os, bot
        insert(site.siteId(), "production", 1, first, "20:30", "pageview", "/pricing", "google.com", "", "DE",
                "desktop", "Firefox", "Linux", false, UUID.randomUUID());
        insert(site.siteId(), "production", 1, first, "23:30", "pageview", "/", "shop.example.com", "", "DE",
                "desktop", "Firefox", "Linux", false, UUID.randomUUID());
        final UUID pageview = UUID.randomUUID();
        insert(site.siteId(), "production", 1, second, "09:10", "pageview", "/", "", "", "DE", "desktop", "Firefox",
                "Linux", false, pageview);
        insert(site.siteId(), "production", 2, second, "09:50", "pageview", "/pricing", "google.com", "newsletter",
                "", "mobile", "Safari", "iOS", false, UUID.randomUUID());
        // Stored twice, as after a retry the deduplication missed: counted once.
        insert(site.siteId(), "production", 1, second, "09:10", "pageview", "/", "", "", "DE", "desktop", "Firefox",
                "Linux", false, pageview);
        insert(site.siteId(), "production", 2, second, "14:00", "signup", "/", "", "", "", "mobile", "Safari", "iOS",
                false, signup);
        insert(site.siteId(), "production", 2, second, "14:00", "signup", "/", "", "", "", "mobile", "Safari", "iOS",
                false, signup);
        // Never counted: a bot, another environment, another site, a date before the range.
        insert(site.siteId(), "production", 3, second, "10:00", "pageview", "/", "", "", "US", "desktop", "Chrome",
                "Linux", true, UUID.randomUUID());
        insert(site.siteId(), "staging", 4, second, "10:00", "pageview", "/", "", "", "US", "desktop", "Chrome",
                "Linux", false, UUID.randomUUID());
        insert(UUID.randomUUID(), "production", 5, second, "10:00", "pageview", "/", "", "", "US", "desktop",
                "Chrome", "Linux", false, UUID.randomUUID());
        insert(site.siteId(), "production", 6, first.minusDays(1), "10:00", "pageview", "/", "", "", "US", "desktop",
                "Chrome", "Linux", false, UUID.randomUUID());
    }

    private void insert(final UUID siteId, final String environment, final long visitor, final LocalDate date,
            final String time, final String name, final String path, final String referrer, final String utmSource,
            final String country, final String device, final String browser, final String os, final boolean bot,
            final UUID eventId) {
        final String at = UTC.format(date.atTime(LocalTime.parse(time)).atZone(BERLIN).toInstant());
        new JdbcTemplate(clickHouse).update("""
                INSERT INTO events (site_id, environment, local_date, timestamp, received_at, event_id, name,
                    visitor_id, hostname, pathname, referrer_host, utm_source, country_code, device_type, browser, os,
                    is_bot, validation_status, ingest_version)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'shop.example.com', ?, ?, ?, ?, ?, ?, ?, ?, 'unvalidated', 'test')
                """, siteId.toString(), environment, date.toString(), at, at, eventId.toString(), name, visitor, path,
                referrer, utmSource, country, device, browser, os, bot);
    }

    @Test
    void shouldTotalTheRange() {
        // WHEN
        final Map<Metric, Number> totals = stats.aggregate(site, "production", range, Metric.AGGREGATE);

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
                Metric.TIMESERIES);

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
        return stats.breakdown(site, "production", range, dimension, StatsQueries.MAX_BREAKDOWN_ROWS, 0);
    }

    private static StatsRepository.Row row(final String value, final long visitors, final long pageviews) {
        return new StatsRepository.Row(value, visitors, pageviews);
    }

    @Test
    void shouldReturnOnePageOfABreakdown() {
        assertThat(stats.breakdown(site, "production", range, Dimension.PAGE, 1, 1))
                .containsExactly(row("/pricing", 2, 2));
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
        final StatsRepository limited = new StatsRepository(clickHouse,
                new StatsProperties(Duration.ofSeconds(5), 1, DataSize.ofGigabytes(1)));

        // WHEN / THEN
        assertThatThrownBy(() -> limited.aggregate(site, "production", range, Metric.AGGREGATE))
                .isInstanceOf(QueryTooExpensiveException.class);
    }
}
