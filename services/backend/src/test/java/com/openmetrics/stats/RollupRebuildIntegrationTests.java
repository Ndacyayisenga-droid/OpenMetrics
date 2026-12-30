package com.openmetrics.stats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.ClickHouse;
import com.openmetrics.jobs.Job;
import com.openmetrics.sites.SiteAccess.ReadableSite;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@link RollupRebuild} against ClickHouse and PostgreSQL: after a data deletion hid some events of a built day, the
 * job builds that day of every rollup again without them and leaves the other days as they were. A rollup whose job
 * holds its lock fails the job, so the job runner retries it.
 */
@SpringBootTest
class RollupRebuildIntegrationTests extends AbstractIntegrationTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    @ClickHouse
    private DataSource clickHouseSource;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private DailyRollup daily;

    @Autowired
    private SessionRollup sessions;

    @Autowired
    private PageRollup pages;

    @Autowired
    private BreakdownRollup breakdowns;

    @Autowired
    private RollupRebuild rebuild;

    private final LocalDate last = DailyRollup.lastClosedDay(Clock.systemUTC().instant());

    private final LocalDate first = last.minusDays(3);

    private final LocalDate second = last.minusDays(2);

    private JdbcTemplate clickHouse;

    private ReadableSite site;

    @BeforeEach
    void buildTheRollups() {
        clickHouse = new JdbcTemplate(clickHouseSource);
        site = StatsDataset.insert(clickHouseSource, first, second);
        daily.build();
        sessions.build();
        pages.build();
        breakdowns.build();
    }

    @AfterEach
    void releaseLocks() {
        // Expired, not deleted: ShedLock remembers the lock rows it has seen and only updates them afterwards. It
        // stores UTC times without a zone.
        jdbc.update("UPDATE shedlock SET lock_until = timezone('utc', now()) WHERE locked_by = 'rollup-rebuild-test'");
    }

    @Test
    void shouldBuildTheAffectedDayAgainWithoutTheHiddenEvents() {
        // GIVEN visitor 2's events on the second day hidden, as a data deletion hides them
        assertThat(events(second, "pageview")).as("before").isEqualTo(2);
        assertThat(visitorSessions(second, 2)).as("visitor 2's sessions before").isPositive();
        final long visitorOneSessions = visitorSessions(second, 1);
        final long firstDaySessions = sessionCount(first);
        clickHouse.execute("DELETE FROM events WHERE site_id = toUUID('" + site.siteId() + "') AND local_date = toDate('"
                + second + "') AND visitor_id = 2");

        // WHEN
        rebuild.handle(job(second));

        // THEN that day of every rollup is computed again, the first day is unchanged
        assertThat(events(second, "pageview")).as("pageviews of the second day").isOne();
        assertThat(events(second, "signup")).as("signups of the second day").isZero();
        assertThat(events(first, "pageview")).as("pageviews of the first day").isEqualTo(2);
        assertThat(visitorSessions(second, 2)).as("visitor 2's sessions").isZero();
        assertThat(visitorSessions(second, 1)).as("visitor 1's sessions").isEqualTo(visitorOneSessions);
        assertThat(sessionCount(first)).as("sessions of the first day").isEqualTo(firstDaySessions);
        assertThat(clickHouse.queryForObject("""
                SELECT count() FROM breakdowns_daily
                WHERE site_id = toUUID(?) AND local_date = toDate(?) AND dimension = 'page' AND value = '/pricing'
                """, Long.class, site.siteId().toString(), second.toString())).as("visitor 2's page").isZero();
        assertThat(pageviews(second, "/pricing")).as("visitor 2's page in the pages of the visits").isZero();
    }

    @Test
    void shouldRebuildTheSessionThatStartedTheDayBefore() {
        // GIVEN a visit from 23:50 on the first day to 00:05 on the second, built
        StatsDataset.insert(clickHouse, site.siteId(), "production", 7, first, "23:50", "pageview", "/", "", "", "",
                "", "", "", false, UUID.randomUUID());
        StatsDataset.insert(clickHouse, site.siteId(), "production", 7, second, "00:05", "pageview", "/next", "", "",
                "", "", "", "", false, UUID.randomUUID());
        sessions.build();
        pages.build();
        assertThat(sessionEvents(first, 7)).as("events of the visit before").isEqualTo(2);
        assertThat(pageviews(first, "/next")).as("the visit's second page before").isOne();

        // WHEN the second day's event is hidden and that day rebuilt
        clickHouse.execute("DELETE FROM events WHERE site_id = toUUID('" + site.siteId() + "') AND local_date = toDate('"
                + second + "') AND visitor_id = 7");
        rebuild.handle(job(second));

        // THEN the visit, which starts on the first day, no longer counts it
        assertThat(sessionEvents(first, 7)).as("events of the visit").isOne();
        assertThat(pageviews(first, "/next")).as("the visit's second page").isZero();
    }

    @Test
    void shouldIgnoreDaysTheRollupsDoNotHold() {
        // GIVEN a day long before the built days, with an event the rollups do not hold
        final LocalDate old = last.minusYears(1);
        StatsDataset.insert(clickHouse, site.siteId(), "production", 9, old, "12:00", "pageview", "/", "", "", "",
                "", "", "", false, UUID.randomUUID());

        // WHEN
        rebuild.handle(job(old));

        // THEN it is still read from the raw events
        assertThat(events(old, "pageview")).isZero();
    }

    @Test
    void shouldFailWhileARollupJobHoldsItsLock() {
        // GIVEN the sessions job running on another instance
        jdbc.update("""
                INSERT INTO shedlock (name, lock_until, locked_at, locked_by)
                VALUES (?, timezone('utc', now()) + interval '5 minutes', timezone('utc', now()), 'rollup-rebuild-test')
                ON CONFLICT (name) DO UPDATE SET lock_until = EXCLUDED.lock_until, locked_by = EXCLUDED.locked_by
                """, SessionRollup.JOB);

        // WHEN / THEN the job fails, to be retried
        assertThatThrownBy(() -> rebuild.handle(job(second))).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(SessionRollup.JOB);
    }

    private Job job(final LocalDate day) {
        return new Job(UUID.randomUUID(), RollupRebuild.TYPE,
                JSON.valueToTree(Map.of("days", List.of(day.toString()))), 1, 20);
    }

    /** The pageviews of a page in the visits that started on the day, from {@code pages_daily}. */
    private long pageviews(final LocalDate day, final String page) {
        final Long pageviews = clickHouse.queryForObject("""
                SELECT sum(pageviews) FROM pages_daily
                WHERE site_id = toUUID(?) AND environment = 'production' AND local_date = toDate(?) AND page = ?
                """, Long.class, site.siteId().toString(), day.toString(), page);
        return pageviews == null ? 0 : pageviews;
    }

    private long events(final LocalDate day, final String name) {
        final Long events = clickHouse.queryForObject("""
                SELECT sum(events) FROM events_daily
                WHERE site_id = toUUID(?) AND environment = 'production' AND local_date = toDate(?) AND name = ?
                """, Long.class, site.siteId().toString(), day.toString(), name);
        return events == null ? 0 : events;
    }

    private long visitorSessions(final LocalDate day, final long visitor) {
        final Long count = clickHouse.queryForObject("""
                SELECT count() FROM sessions WHERE site_id = toUUID(?) AND environment = 'production'
                  AND local_date = toDate(?) AND visitor_id = ?
                """, Long.class, site.siteId().toString(), day.toString(), visitor);
        return count == null ? 0 : count;
    }

    private long sessionEvents(final LocalDate day, final long visitor) {
        final Long events = clickHouse.queryForObject("""
                SELECT sum(events) FROM sessions WHERE site_id = toUUID(?) AND environment = 'production'
                  AND local_date = toDate(?) AND visitor_id = ?
                """, Long.class, site.siteId().toString(), day.toString(), visitor);
        return events == null ? 0 : events;
    }

    private long sessionCount(final LocalDate day) {
        final Long count = clickHouse.queryForObject("""
                SELECT count() FROM sessions WHERE site_id = toUUID(?) AND environment = 'production'
                  AND local_date = toDate(?)
                """, Long.class, site.siteId().toString(), day.toString());
        return count == null ? 0 : count;
    }
}
