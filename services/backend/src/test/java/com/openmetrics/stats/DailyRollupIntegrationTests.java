package com.openmetrics.stats;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.ClickHouse;
import com.openmetrics.sites.SiteAccess.ReadableSite;
import java.time.Clock;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * {@link DailyRollup} against ClickHouse and PostgreSQL in Testcontainers: the rollup gives the same numbers as the
 * raw events for the same days, a range mixes built days with today, a rebuild picks up changed days, and a job that
 * did not run for a while builds every day it missed.
 */
@SpringBootTest
class DailyRollupIntegrationTests extends AbstractIntegrationTest {

    @Autowired
    @ClickHouse
    private DataSource clickHouse;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private StatsProperties limits;

    @Autowired
    private RollupWindow window;

    @Autowired
    private DailyRollup rollup;

    /** The last day the job builds now, and the days of the dataset, which it recomputes. */
    private final LocalDate last = DailyRollup.lastClosedDay(Clock.systemUTC().instant());

    private final LocalDate first = last.minusDays(3);

    private final LocalDate second = last.minusDays(2);

    /** Reads the built days from the rollup, without the minute of caching. */
    private StatsRepository fromRollup() {
        return new StatsRepository(clickHouse, limits, new RollupWindow(jdbc) {

            @Override
            RollupWindow.@Nullable Days current() {
                return read();
            }
        });
    }

    /** Builds without the job's lock: the scheduled job does not run in tests (AbstractIntegrationTest). */
    private void build() {
        rollup.build();
    }

    private StatsRange range(final LocalDate from, final LocalDate to) {
        return StatsRange.resolve("custom", from.toString(), to.toString(), StatsDataset.BERLIN, Clock.systemUTC());
    }

    @Test
    void shouldGiveTheSameNumbersFromTheRollupAsFromTheRawEvents() {
        // GIVEN
        final ReadableSite site = StatsDataset.insert(clickHouse, first, second);
        final StatsRange range = range(first, second);

        // WHEN
        build();

        // THEN: both days are built, and read from the rollup they give the raw numbers
        final RollupWindow.Days built = window.read();
        assertThat(built).isNotNull();
        assertThat(built.from()).isBeforeOrEqualTo(first);
        assertThat(built.through()).isEqualTo(last);
        final StatsRepository raw = StatsDataset.raw(clickHouse, limits);
        assertThat(fromRollup().aggregate(site, "production", range, Metric.EVENTS))
                .isEqualTo(raw.aggregate(site, "production", range, Metric.EVENTS))
                .containsEntry(Metric.PAGEVIEWS, 4L).containsEntry(Metric.VISITORS, 3L)
                .containsEntry(Metric.CUSTOM_EVENTS, 1L);
        assertThat(fromRollup().timeseries(site, "production", range, Interval.DAY, EnumSet.of(Metric.PAGEVIEWS, Metric.VISITORS, Metric.CUSTOM_EVENTS)))
                .isEqualTo(raw.timeseries(site, "production", range, Interval.DAY, EnumSet.of(Metric.PAGEVIEWS, Metric.VISITORS, Metric.CUSTOM_EVENTS)))
                .hasSize(2);
        // One row per date, environment and name; duplicates counted once and the bot left out.
        assertThat(new JdbcTemplate(clickHouse).query("""
                SELECT local_date, environment, name, events, uniqExactMerge(visitors) FROM events_daily
                WHERE site_id = ? GROUP BY local_date, environment, name, events ORDER BY local_date, environment, name
                """, (row, number) -> List.of(row.getString(1), row.getString(2), row.getString(3), row.getLong(4),
                row.getLong(5)), site.siteId().toString())).containsExactly(
                List.of(first.minusDays(1).toString(), "production", "pageview", 1L, 1L),
                List.of(first.toString(), "production", "pageview", 2L, 1L),
                List.of(second.toString(), "production", "pageview", 2L, 2L),
                List.of(second.toString(), "production", "signup", 1L, 1L),
                List.of(second.toString(), "staging", "pageview", 1L, 1L));
    }

    @Test
    void shouldGiveTheSameEventsByNameFromTheRollupAsFromTheRawEvents() {
        // GIVEN: the dataset's signup and a click by visitor 1 on both days, built, and a click today
        final ReadableSite site = StatsDataset.insert(clickHouse, first, second);
        final JdbcTemplate events = new JdbcTemplate(clickHouse);
        for (final LocalDate day : List.of(first, second)) {
            StatsDataset.insert(events, site.siteId(), "production", 1, day, "12:00", "click", "/", "", "", "", "",
                    "", "", false, UUID.randomUUID());
        }
        build();
        final LocalDate today = LocalDate.now(StatsDataset.BERLIN);
        StatsDataset.insert(events, site.siteId(), "production", 1, today, "00:01", "click", "/", "", "", "", "",
                "", "", false, UUID.randomUUID());

        // WHEN
        final StatsRange range = range(first.minusDays(1), today);

        // THEN: visitors of a name are summed over the days, built or not, as in the raw events
        assertThat(fromRollup().events(site, "production", range, 10, 0))
                .isEqualTo(StatsDataset.raw(clickHouse, limits).events(site, "production", range, 10, 0))
                .isEqualTo(new StatsRepository.Page<>(List.of(new StatsRepository.EventRow("click", 3, 3),
                        new StatsRepository.EventRow("signup", 1, 1)), false));
    }

    @Test
    void shouldReadTodayRawNextToBuiltDays() {
        // GIVEN: the dataset, built, and a pageview today
        final ReadableSite site = StatsDataset.insert(clickHouse, first, second);
        build();
        final LocalDate today = LocalDate.now(StatsDataset.BERLIN);
        StatsDataset.insert(new JdbcTemplate(clickHouse), site.siteId(), "production", 1, today, "00:01", "pageview",
                "/", "", "", "", "", "", "", false, UUID.randomUUID());

        // WHEN
        final StatsRange range = range(first, today);
        final List<StatsRepository.Point> points = fromRollup().timeseries(site, "production", range, Interval.DAY,
                EnumSet.of(Metric.PAGEVIEWS));

        // THEN
        assertThat(points).extracting(point -> point.values().get(Metric.PAGEVIEWS)).containsExactly(2L, 2L, 1L);
        assertThat(fromRollup().aggregate(site, "production", range, EnumSet.of(Metric.PAGEVIEWS, Metric.VISITORS)))
                .isEqualTo(StatsDataset.raw(clickHouse, limits).aggregate(site, "production", range,
                        EnumSet.of(Metric.PAGEVIEWS, Metric.VISITORS)));
    }

    @Test
    void shouldRebuildTheLastSevenDays() {
        // GIVEN: a built day whose events are then deleted, as the deletion lifecycle does
        final ReadableSite site = StatsDataset.insert(clickHouse, first, second);
        build();
        new JdbcTemplate(clickHouse).update(
                "DELETE FROM events WHERE site_id = ? AND local_date = ?",
                site.siteId().toString(), first.toString());

        // WHEN
        build();

        // THEN
        assertThat(fromRollup().aggregate(site, "production", range(first, first), EnumSet.of(Metric.PAGEVIEWS)))
                .containsEntry(Metric.PAGEVIEWS, 0L);
    }

    @Test
    void shouldBuildEveryDayItMissed() {
        // GIVEN: an event ten days before the last closed day, and a job that last built the day before it (the test
        // only records that day as built)
        final LocalDate missed = last.minusDays(10);
        final ReadableSite site = StatsDataset.insert(clickHouse, missed, missed);
        jdbc.update("""
                INSERT INTO rollup_progress (rollup, built_from, built_through) VALUES (?, ?, ?)
                ON CONFLICT (rollup) DO UPDATE SET built_from = LEAST(rollup_progress.built_from, EXCLUDED.built_from),
                    built_through = EXCLUDED.built_through
                """, RollupWindow.EVENTS_DAILY, missed.minusDays(1), missed.minusDays(1));

        // WHEN
        build();

        // THEN
        assertThat(window.read()).extracting(RollupWindow.Days::through).isEqualTo(last);
        assertThat(new JdbcTemplate(clickHouse).queryForObject(
                "SELECT sum(events) FROM events_daily WHERE site_id = ? AND local_date = ?", Long.class,
                site.siteId().toString(), missed.toString())).isPositive();
    }
}
