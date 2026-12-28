package com.openmetrics.usage;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.ClickHouse;
import com.openmetrics.Jobs;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.sql.Date;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * {@link UsageMetering} against ClickHouse and PostgreSQL in Testcontainers, at noon UTC today: the closed days get
 * billable, duplicate and rejected events, without bots; late events count on the day they were received; a metered
 * day never changes; a site's open days close on demand; and the ingest counters are reconciled with ClickHouse.
 *
 * <p>Each test uses new sites, deleted afterwards; their ledger rows stay (they cannot be deleted), and other tests'
 * sites may get rows too.
 */
@SpringBootTest
class UsageMeteringIntegrationTests extends AbstractIntegrationTest {

    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")
            .withZone(ZoneOffset.UTC);

    private static final LocalDate TODAY = LocalDate.now(ZoneOffset.UTC);

    /** The last closed day at noon. */
    private static final LocalDate DAY = TODAY.minusDays(1);

    @Autowired
    @ClickHouse
    private DataSource clickHouseDataSource;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private Jobs jobs;

    private JdbcTemplate clickHouse;

    @Autowired
    private UsagePeriods periods;

    @Autowired
    private Quotas quotas;

    private SimpleMeterRegistry meters;

    private UsageMetering metering;

    private UUID organization;

    private UUID site;

    @BeforeEach
    void createSite() {
        clickHouse = new JdbcTemplate(clickHouseDataSource);
        meters = new SimpleMeterRegistry();
        metering = new UsageMetering(clickHouseDataSource, jdbc, jobs, meters,
                Clock.fixed(TODAY.atTime(12, 0).toInstant(ZoneOffset.UTC), ZoneOffset.UTC), periods, quotas);
        organization = jdbc.queryForObject("INSERT INTO organizations (name) VALUES ('Usage tests') RETURNING id",
                UUID.class);
        site = newSite();
    }

    @AfterEach
    void deleteSites() {
        jdbc.update("DELETE FROM organizations WHERE id = ?", organization);
    }

    private UUID newSite() {
        return jdbc.queryForObject("INSERT INTO sites (organization_id, name, timezone) VALUES (?, 'Shop', 'UTC') "
                + "RETURNING id", UUID.class, organization);
    }

    /** Stores an event in ClickHouse, received at the given time (UTC) with that day as local date. */
    private void event(final UUID siteId, final UUID eventId, final Instant receivedAt, final boolean bot) {
        clickHouse.update("""
                INSERT INTO events (site_id, environment, local_date, timestamp, received_at, event_id, name, is_bot,
                    validation_status, ingest_version)
                VALUES (?, 'production', ?, ?, ?, ?, 'pageview', ?, 'valid', 'test')
                """, siteId.toString(), receivedAt.atZone(ZoneOffset.UTC).toLocalDate().toString(),
                TIMESTAMP.format(receivedAt), TIMESTAMP.format(receivedAt), eventId.toString(), bot);
    }

    private void event(final UUID eventId, final Instant receivedAt) {
        event(site, eventId, receivedAt, false);
    }

    /** What ingest counted for the site on a day. */
    private void counted(final UUID siteId, final LocalDate day, final long stored, final long bots,
            final long retried, final long rejected) {
        jdbc.update("""
                INSERT INTO ingest_daily_counts (site_id, environment, day, organization_id, stored_events, bot_events,
                    retried_events, rejected_events)
                VALUES (?, 'production', ?, ?, ?, ?, ?, ?)
                ON CONFLICT (site_id, environment, day) DO UPDATE SET stored_events = EXCLUDED.stored_events,
                    retried_events = EXCLUDED.retried_events, rejected_events = EXCLUDED.rejected_events
                """, siteId, Date.valueOf(day), organization, stored, bots, retried, rejected);
    }

    private static Instant at(final LocalDate day, final int hour, final int minute) {
        return day.atTime(hour, minute).toInstant(ZoneOffset.UTC);
    }

    /** The site's ledger rows of a day: organization, billable, duplicate and rejected events. */
    private List<List<Object>> ledger(final UUID siteId, final LocalDate day) {
        return jdbc.query("""
                SELECT organization_id, billable_events, duplicate_events, rejected_events FROM usage_daily
                WHERE site_id = ? AND environment = 'production' AND day = ? AND kind = 'metered'
                """, (row, number) -> List.of(row.getObject(1, UUID.class), row.getLong(2), row.getLong(3),
                row.getLong(4)), siteId, Date.valueOf(day));
    }

    private double deviations() {
        return meters.counter(UsageMetering.DEVIATIONS_METRIC).count();
    }

    @Test
    void shouldMeterBillableDuplicateAndRejectedEventsOfAClosedDayWithoutBots() {
        // GIVEN: one event stored twice, another once, a bot, and an event today
        final UUID twice = UUID.randomUUID();
        event(twice, at(DAY, 10, 0));
        event(twice, at(DAY, 10, 1));
        event(UUID.randomUUID(), at(DAY, 11, 0));
        event(site, UUID.randomUUID(), at(DAY, 12, 0), true);
        counted(site, DAY, 3, 1, 1, 2);
        event(UUID.randomUUID(), at(TODAY, 1, 0));
        final UUID onlyBots = newSite();
        event(onlyBots, UUID.randomUUID(), at(DAY, 12, 0), true);
        counted(onlyBots, DAY, 0, 1, 0, 0);

        // WHEN
        metering.meterClosedDays();

        // THEN: two billable, the second copy and the acknowledged retry duplicates; today is still open
        assertThat(ledger(site, DAY)).containsExactly(List.of(organization, 2L, 2L, 2L));
        assertThat(ledger(site, TODAY)).as("today").isEmpty();
        assertThat(ledger(onlyBots, DAY)).as("a site with bots only").isEmpty();
    }

    @Test
    void shouldCountLateEventsOnTheDayTheyWereReceived() {
        // GIVEN: an event that happened five days ago but was received on the day, and a retry across midnight
        clickHouse.update("""
                INSERT INTO events (site_id, environment, local_date, timestamp, received_at, event_id, name, is_bot,
                    validation_status, ingest_version)
                VALUES (?, 'production', ?, ?, ?, ?, 'signup', false, 'valid', 'test')
                """, site.toString(), DAY.toString(), TIMESTAMP.format(at(DAY.minusDays(5), 9, 0)),
                TIMESTAMP.format(at(DAY, 8, 0)), UUID.randomUUID().toString());
        final UUID retried = UUID.randomUUID();
        event(retried, at(DAY.minusDays(1), 23, 30));
        event(retried, at(DAY, 0, 10));

        // WHEN
        metering.meterClosedDays();

        // THEN: the retry is billed on the day it was first received, its copy is a duplicate on the next
        assertThat(ledger(site, DAY.minusDays(1))).containsExactly(List.of(organization, 1L, 0L, 0L));
        assertThat(ledger(site, DAY)).containsExactly(List.of(organization, 1L, 1L, 0L));
        assertThat(ledger(site, DAY.minusDays(5))).as("the day it happened").isEmpty();
    }

    @Test
    void shouldNeverChangeAMeteredDay() {
        // GIVEN
        event(UUID.randomUUID(), at(DAY, 9, 0));
        counted(site, DAY, 1, 0, 0, 0);
        metering.meterClosedDays();
        final UUID run = jdbc.queryForObject("SELECT job_run_id FROM usage_daily WHERE site_id = ?", UUID.class, site);

        // WHEN: more events of that day turn up, and the job runs again
        event(UUID.randomUUID(), at(DAY, 23, 59));
        counted(site, DAY, 2, 0, 0, 5);
        metering.meterClosedDays();

        // THEN
        assertThat(ledger(site, DAY)).containsExactly(List.of(organization, 1L, 0L, 0L));
        assertThat(jdbc.queryForObject("SELECT job_run_id FROM usage_daily WHERE site_id = ?", UUID.class, site))
                .as("run that wrote the row").isEqualTo(run);
    }

    @Test
    void shouldCloseTheOpenDaysOfOneSiteOnDemand() {
        // GIVEN: events today for this site and another
        final UUID other = newSite();
        event(UUID.randomUUID(), at(TODAY, 9, 0));
        event(other, UUID.randomUUID(), at(TODAY, 9, 0), false);
        counted(site, TODAY, 1, 0, 0, 0);

        // WHEN
        metering.closeOpenDays(site);

        // THEN: today is in the ledger for this site only, and stays as it is
        assertThat(ledger(site, TODAY)).containsExactly(List.of(organization, 1L, 0L, 0L));
        assertThat(ledger(other, TODAY)).as("other site").isEmpty();
        event(UUID.randomUUID(), at(TODAY, 11, 0));
        metering.closeOpenDays(site);
        assertThat(ledger(site, TODAY)).containsExactly(List.of(organization, 1L, 0L, 0L));
    }

    @Test
    void shouldReconcileTheIngestCountersWithClickHouse() {
        // GIVEN: matching counts for one site; for another, ingest counted no event (it lost its counts)
        event(UUID.randomUUID(), at(TODAY, 8, 0));
        counted(site, TODAY, 1, 0, 0, 0);
        final UUID lost = newSite();
        event(lost, UUID.randomUUID(), at(TODAY, 8, 0), false);

        // WHEN
        metering.closeOpenDays(site);
        final double matching = deviations();
        metering.closeOpenDays(lost);
        metering.closeOpenDays(lost);

        // THEN: a row is reconciled once, when it is written: only the second deviates; its organization comes from the site
        assertThat(matching).as("deviations of matching counts").isZero();
        assertThat(deviations()).as("deviations").isEqualTo(1);
        // Its organization comes from the site.
        assertThat(ledger(lost, TODAY)).containsExactly(List.of(organization, 1L, 0L, 0L));
    }

    @Test
    void shouldMeterRejectedEventsOfADayWithoutStoredEvents() {
        // GIVEN
        counted(site, DAY, 0, 0, 0, 3);

        // WHEN
        metering.meterClosedDays();

        // THEN
        assertThat(ledger(site, DAY)).containsExactly(List.of(organization, 0L, 0L, 3L));
    }
}
