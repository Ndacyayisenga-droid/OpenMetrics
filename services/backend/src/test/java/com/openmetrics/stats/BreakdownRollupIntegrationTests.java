package com.openmetrics.stats;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.ClickHouse;
import com.openmetrics.sites.SiteAccess.ReadableSite;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * {@link BreakdownRollup} against ClickHouse and PostgreSQL in Testcontainers: every dimension's breakdown is the same
 * from the rollup as from the raw events, also for a range that mixes built days with today; a rebuild picks up
 * changed days; and a dimension whose days lag behind is built from where it stopped.
 */
@SpringBootTest
class BreakdownRollupIntegrationTests extends AbstractIntegrationTest {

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
    private BreakdownRollup rollup;

    /** The last day the job builds now, and the days of the dataset, which it recomputes. */
    private final LocalDate last = DailyRollup.lastClosedDay(Clock.systemUTC().instant());

    private final LocalDate first = last.minusDays(3);

    private final LocalDate second = last.minusDays(2);

    /** Reads the built days from the rollup, without the minute of caching. */
    private StatsRepository fromRollup() {
        return new StatsRepository(clickHouse, limits, new RollupWindow(jdbc) {

            @Override
            RollupWindow.@Nullable Days current(final String rollup) {
                return read(rollup);
            }
        });
    }

    private StatsRange range(final LocalDate from, final LocalDate to) {
        return StatsRange.resolve("custom", from.toString(), to.toString(), StatsDataset.BERLIN, Clock.systemUTC());
    }

    @Test
    void shouldGiveTheSameBreakdownsFromTheRollupAsFromTheRawEvents() {
        // GIVEN: the dataset, built, and a pageview today, which stays raw
        final ReadableSite site = StatsDataset.insert(clickHouse, first, second);
        rollup.build();
        final LocalDate today = LocalDate.now(StatsDataset.BERLIN);
        StatsDataset.insert(new JdbcTemplate(clickHouse), site.siteId(), "production", 1, today, "00:01", "pageview",
                "/pricing", "", "", "DE", "desktop", "Firefox", "Linux", false, UUID.randomUUID());
        final StatsRepository raw = StatsDataset.raw(clickHouse, limits);

        for (final Dimension dimension : Dimension.values()) {
            // THEN: every dimension is built up to the last closed day
            assertThat(window.read(dimension.rollup())).as("%s: built days", dimension).isNotNull()
                    .extracting(RollupWindow.Days::through).isEqualTo(last);
            // and gives the raw result, for built days only and next to today
            for (final StatsRange range : List.of(range(first, second), range(first.minusDays(1), today))) {
                assertThat(fromRollup().breakdown(site, "production", range, dimension, 100, 0))
                        .as("%s from %s to %s", dimension, range.from(), range.to())
                        .isEqualTo(raw.breakdown(site, "production", range, dimension, 100, 0));
            }
        }
        // Pages over both days: visitor 1's "/" on both days counts as two (date, visitor) pairs, the retried
        // pageview once; today's "/pricing" is read raw.
        assertThat(fromRollup().breakdown(site, "production", range(first, today), Dimension.PAGE, 100, 0))
                .isEqualTo(new StatsRepository.Page<>(List.of(new StatsRepository.Row("/pricing", 3, 3),
                        new StatsRepository.Row("/", 2, 2)), false));
        assertThat(new JdbcTemplate(clickHouse).queryForObject(
                "SELECT count() FROM breakdowns_daily_staging WHERE site_id = toUUID(?)", Long.class,
                site.siteId().toString())).as("staging after the run").isZero();
    }

    @Test
    void shouldPageThroughBuiltDaysAsThroughRawEvents() {
        // GIVEN
        final ReadableSite site = StatsDataset.insert(clickHouse, first, second);
        rollup.build();

        // WHEN: one row per page
        final StatsRepository.Page<StatsRepository.Row> firstPage = fromRollup().breakdown(site, "production",
                range(first, second), Dimension.PAGE, 1, 0);
        final StatsRepository.Page<StatsRepository.Row> secondPage = fromRollup().breakdown(site, "production",
                range(first, second), Dimension.PAGE, 1, 1);

        // THEN: equal on visitors and pageviews, so ordered by value
        assertThat(List.of(firstPage, secondPage)).containsExactly(
                new StatsRepository.Page<>(List.of(new StatsRepository.Row("/", 2, 2)), true),
                new StatsRepository.Page<>(List.of(new StatsRepository.Row("/pricing", 2, 2)), false));
    }

    @Test
    void shouldRebuildTheLastSevenDays() {
        // GIVEN: a built day whose events are then deleted, as the deletion lifecycle does
        final ReadableSite site = StatsDataset.insert(clickHouse, first, second);
        rollup.build();
        new JdbcTemplate(clickHouse).update("DELETE FROM events WHERE site_id = ? AND local_date = ?",
                site.siteId().toString(), first.toString());

        // WHEN
        rollup.build();

        // THEN
        assertThat(fromRollup().breakdown(site, "production", range(first, first), Dimension.COUNTRY, 10, 0).rows())
                .isEmpty();
    }

    @Test
    void shouldBuildFromWhereTheMostBehindDimensionStopped() {
        // GIVEN: a pageview ten days before the last closed day, every dimension built up to the last closed day but
        // the operating system, which stopped the day before that pageview (as a dimension added later would)
        final LocalDate missed = last.minusDays(10);
        final ReadableSite site = StatsDataset.insert(clickHouse, missed, missed);
        for (final Dimension dimension : Dimension.values()) {
            final LocalDate through = dimension == Dimension.OS ? missed.minusDays(1) : last;
            jdbc.update("""
                    INSERT INTO rollup_progress (rollup, built_from, built_through) VALUES (?, ?, ?)
                    ON CONFLICT (rollup) DO UPDATE SET built_from = LEAST(rollup_progress.built_from,
                        EXCLUDED.built_from), built_through = EXCLUDED.built_through
                    """, dimension.rollup(), missed.minusDays(1), through);
        }

        // WHEN
        rollup.build();

        // THEN
        assertThat(window.read(Dimension.OS.rollup())).extracting(RollupWindow.Days::through).isEqualTo(last);
        assertThat(new JdbcTemplate(clickHouse).queryForObject(
                "SELECT sum(pageviews) FROM breakdowns_daily WHERE site_id = ? AND local_date = ? AND dimension = 'os'",
                Long.class, site.siteId().toString(), missed.toString())).isPositive();
    }
}
