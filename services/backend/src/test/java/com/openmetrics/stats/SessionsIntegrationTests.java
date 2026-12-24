package com.openmetrics.stats;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.ClickHouse;
import com.openmetrics.sites.SiteAccess.ReadableSite;
import com.openmetrics.stats.StatsRepository.Session;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Sessions (docs/ARCHITECTURE.md section 6.3) against ClickHouse and PostgreSQL in Testcontainers: computed from known
 * raw events at query time, built into {@code sessions} by {@link SessionRollup}, and read from both for one range.
 */
@SpringBootTest
class SessionsIntegrationTests extends AbstractIntegrationTest {

    @Autowired
    @ClickHouse
    private DataSource clickHouse;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private StatsProperties limits;

    @Autowired
    private SessionRollup rollup;

    /** The start date of the dataset, its day before and its day after; all three are built by the job now. */
    private final LocalDate day = SessionRollup.lastBuildableDay(Clock.systemUTC().instant()).minusDays(2);

    private final LocalDate before = day.minusDays(1);

    private final LocalDate after = day.plusDays(1);

    private final ReadableSite site = new ReadableSite(UUID.randomUUID(), UUID.randomUUID(),
            StatsDataset.BERLIN.getId(), "EUR");

    private JdbcTemplate events;

    @BeforeEach
    void insertEvents() {
        events = new JdbcTemplate(clickHouse);
        // Visitor 1: four events in 25 minutes, one of them sent twice; then, 35 minutes later, one more.
        final UUID retried = UUID.randomUUID();
        event(1, day, "10:00", "pageview", "/a", "www.google.com", UUID.randomUUID());
        event(1, day, "10:10", "pageview", "/b", "", retried);
        event(1, day, "10:10:05", "pageview", "/b", "", retried);
        event(1, day, "10:20", "signup", "/b", "", UUID.randomUUID());
        event(1, day, "10:25", "pageview", "/c", "", UUID.randomUUID());
        event(1, day, "11:00", "pageview", "/d", "", UUID.randomUUID());
        // Visitor 2: active before midnight, carried over to the next day by ingest (same visitor_id).
        event(2, day, "23:50", "pageview", "/x", "news.example.org", UUID.randomUUID());
        event(2, after, "00:10", "pageview", "/y", "", UUID.randomUUID());
        event(2, after, "00:20", "pageview", "/z", "", UUID.randomUUID());
        // Visitor 3: a visit that started the day before and was carried over into the day.
        event(3, before, "23:55", "pageview", "/p", "", UUID.randomUUID());
        event(3, day, "00:05", "pageview", "/q", "", UUID.randomUUID());
        // Visitors 5 and 6: a gap of exactly 30 minutes, and one millisecond more.
        event(5, day, "12:00", "pageview", "/e", "", UUID.randomUUID());
        event(5, day, "12:30", "pageview", "/f", "", UUID.randomUUID());
        event(6, day, "12:00", "pageview", "/g", "", UUID.randomUUID());
        event(6, day, "12:30:00.001", "pageview", "/h", "", UUID.randomUUID());
        // Visitor 7: only a custom event, no pageview.
        event(7, day, "15:00", "download", "/files", "", UUID.randomUUID());
        // Left out: a bot, another environment, another site.
        StatsDataset.insert(events, site.siteId(), "production", 4, day, "14:00", "pageview", "/bot", "", "", "DE",
                "desktop", "Chrome", "Linux", true, UUID.randomUUID());
        StatsDataset.insert(events, site.siteId(), "staging", 8, day, "14:00", "pageview", "/staging", "", "", "DE",
                "desktop", "Chrome", "Linux", false, UUID.randomUUID());
        StatsDataset.insert(events, UUID.randomUUID(), "production", 9, day, "14:00", "pageview", "/other", "", "",
                "DE", "desktop", "Chrome", "Linux", false, UUID.randomUUID());
    }

    private void event(final long visitor, final LocalDate date, final String time, final String name,
            final String path, final String referrer, final UUID eventId) {
        StatsDataset.insert(events, site.siteId(), "production", visitor, date, time, name, path, referrer, "", "DE",
                "desktop", "Firefox", "Linux", false, eventId);
    }

    private Instant at(final LocalDate date, final String time) {
        return date.atTime(LocalTime.parse(time)).atZone(StatsDataset.BERLIN).toInstant();
    }

    private StatsRange range(final LocalDate from, final LocalDate to) {
        return StatsRange.resolve("custom", from.toString(), to.toString(), StatsDataset.BERLIN, Clock.systemUTC());
    }

    /** A repository that reads the given start dates from {@code sessions} and the others from the raw events. */
    private StatsRepository reading(final RollupWindow.@Nullable Days built) {
        return new StatsRepository(clickHouse, limits, new RollupWindow(jdbc) {

            @Override
            RollupWindow.@Nullable Days current(final String name) {
                return built;
            }
        });
    }

    /** The sessions that start on the day, as the dataset defines them. */
    private List<Session> expectedOnTheDay() {
        final String noChannel = "";
        return List.of(
                new Session(day, 1, at(day, "10:00"), at(day, "10:25"), 4, 3, "/a", "/c", "www.google.com", noChannel),
                new Session(day, 1, at(day, "11:00"), at(day, "11:00"), 1, 1, "/d", "/d", "", noChannel),
                new Session(day, 5, at(day, "12:00"), at(day, "12:30"), 2, 2, "/e", "/f", "", noChannel),
                new Session(day, 6, at(day, "12:00"), at(day, "12:00"), 1, 1, "/g", "/g", "", noChannel),
                new Session(day, 6, at(day, "12:30:00.001"), at(day, "12:30:00.001"), 1, 1, "/h", "/h", "", noChannel),
                new Session(day, 7, at(day, "15:00"), at(day, "15:00"), 1, 0, "", "", "", noChannel),
                new Session(day, 2, at(day, "23:50"), at(after, "00:20"), 3, 3, "/x", "/z", "news.example.org",
                        noChannel));
    }

    @Test
    void shouldComputeTheSessionsOfADayFromTheRawEvents() {
        // WHEN
        final List<Session> sessions = reading(null).sessions(site, "production", range(day, day));

        // THEN
        assertThat(sessions).containsExactlyElementsOf(expectedOnTheDay());
    }

    @Test
    void shouldCountAVisitCarriedOverFromTheDayBeforeOnItsStartDate() {
        // WHEN
        final List<Session> sessions = reading(null).sessions(site, "production", range(before, before));

        // THEN
        assertThat(sessions).containsExactly(new Session(before, 3, at(before, "23:55"), at(day, "00:05"), 2, 2,
                "/p", "/q", "", ""));
    }

    @Test
    void shouldBuildTheSameSessionsIntoTheTable() {
        // WHEN
        rollup.build();

        // THEN: the job built the day and the days around it, and the table gives the raw result
        assertThat(new RollupWindow(jdbc).read(RollupWindow.SESSIONS)).as("built days").satisfies(days -> {
            assertThat(days).isNotNull();
            assertThat(days.from()).isBeforeOrEqualTo(before);
            assertThat(days.through()).isEqualTo(SessionRollup.lastBuildableDay(Clock.systemUTC().instant()));
        });
        assertThat(events.queryForList("SELECT environment FROM sessions WHERE site_id = toUUID(?) AND local_date = ?",
                String.class, site.siteId().toString(), day.toString())).as("rows in sessions")
                .containsOnly("production", "staging").filteredOn("production"::equals).hasSize(7);
        // Only this site's rows: other test classes leave rows of their own sites in the staging table.
        assertThat(events.queryForObject("SELECT count() FROM sessions_staging WHERE site_id = toUUID(?)", Long.class,
                site.siteId().toString())).as("staging after the run").isZero();
        final RollupWindow.Days days = new RollupWindow.Days(before, after);
        assertThat(reading(days).sessions(site, "production", range(day, day)))
                .containsExactlyElementsOf(expectedOnTheDay());
    }

    @Test
    void shouldReadBuiltDaysFromTheTableAndTheOthersFromTheRawEvents() {
        // GIVEN: only the day is built
        rollup.build();
        final List<Session> raw = reading(null).sessions(site, "production", range(before, after));

        // WHEN
        final List<Session> mixed = reading(new RollupWindow.Days(day, day)).sessions(site, "production",
                range(before, after));

        // THEN
        assertThat(mixed).containsExactlyElementsOf(raw).hasSize(1 + 7 + 0);
    }
}
