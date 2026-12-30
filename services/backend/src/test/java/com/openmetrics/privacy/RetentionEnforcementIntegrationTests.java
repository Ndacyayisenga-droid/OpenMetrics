package com.openmetrics.privacy;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.ClickHouse;
import com.openmetrics.jobs.JobQueue;
import java.time.Clock;
import java.time.Duration;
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
 * Per-site retention against PostgreSQL and ClickHouse ({@link RetentionEnforcement}): a site that keeps one month
 * loses its older rows in every table, a site that keeps 24 months loses nothing, and a second run finds nothing left.
 * Each test uses a new organization with new sites, so other tests' rows are never touched.
 */
@SpringBootTest
class RetentionEnforcementIntegrationTests extends AbstractIntegrationTest {

    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")
            .withZone(ZoneOffset.UTC);

    private static final Duration WAIT = Duration.ofSeconds(60);

    @Autowired
    private RetentionEnforcement enforcement;

    @Autowired
    private RetentionScheduling scheduling;

    @Autowired
    private JobQueue queue;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    @ClickHouse
    private DataSource clickHouseSource;

    private JdbcTemplate clickHouse;

    private UUID organization;

    @BeforeEach
    void createOrganization() {
        clickHouse = new JdbcTemplate(clickHouseSource);
        organization = jdbc.queryForObject("INSERT INTO organizations (name) VALUES ('Retention tests') RETURNING id",
                UUID.class);
    }

    @AfterEach
    void deleteOrganization() {
        jdbc.update("DELETE FROM sites WHERE organization_id = ?", organization);
        jdbc.update("DELETE FROM organizations WHERE id = ?", organization);
    }

    @Test
    void shouldDeleteOnlyTheExpiredRowsOfSitesThatKeepLess() {
        // GIVEN a site that keeps one month and one that keeps the default, each with rows 0, 20, 40 and 200 days old
        final LocalDate today = LocalDate.now(ZoneOffset.UTC);
        final UUID shortSite = site(1);
        final UUID defaultSite = site(24);
        final List<LocalDate> dates = List.of(today, today.minusDays(20), today.minusDays(40), today.minusDays(200));
        for (final LocalDate date : dates) {
            rows(shortSite, date);
            rows(defaultSite, date);
        }
        final LocalDate firstKept = today.minusMonths(1);

        // WHEN
        final RetentionEnforcement.Result result = enforcement.enforce();
        awaitMutations();

        // THEN
        assertThat(result.skipped()).as("skipped").isFalse();
        assertThat(result.tables()).as("tables with expired rows").isEqualTo(RetentionEnforcement.TABLES.size());
        assertThat(result.rows()).as("2 expired dates in every table").isEqualTo(2L * RetentionEnforcement.TABLES.size());
        for (final String table : RetentionEnforcement.TABLES) {
            assertThat(count(table, shortSite, "local_date < toDate('" + firstKept + "')"))
                    .as("%s: expired rows of the short site", table).isZero();
            assertThat(count(table, shortSite, "local_date >= toDate('" + firstKept + "')"))
                    .as("%s: kept rows of the short site", table).isEqualTo(2);
            assertThat(count(table, defaultSite, "1")).as("%s: rows of the default site", table).isEqualTo(4);
        }

        // WHEN it runs again
        final RetentionEnforcement.Result again = enforcement.enforce();

        // THEN nothing is left to delete, and no mutation is started
        assertThat(again.rows()).as("rows on the second run").isZero();
        assertThat(again.tables()).as("tables on the second run").isZero();
    }

    @Test
    void shouldKeepTheRowsOfAFirstKeptDateAndOfSitesBeingDeleted() {
        // GIVEN rows on the first kept date of a site that keeps three months, and a site that is being deleted
        final LocalDate today = LocalDate.now(ZoneOffset.UTC);
        final UUID site = site(3);
        final UUID deleting = site(1);
        jdbc.update("UPDATE sites SET status = 'deleting' WHERE id = ?", deleting);
        rows(site, today.minusMonths(3));
        rows(site, today.minusMonths(3).minusDays(1));
        rows(deleting, today.minusDays(100));

        // WHEN
        enforcement.enforce();
        awaitMutations();

        // THEN
        assertThat(count("events", site, "local_date = toDate('" + today.minusMonths(3) + "')"))
                .as("first kept date").isEqualTo(1);
        assertThat(count("events", site, "local_date < toDate('" + today.minusMonths(3) + "')"))
                .as("the day before").isZero();
        assertThat(count("events", deleting, "1")).as("left to the deletion request").isEqualTo(1);
    }

    @Test
    void shouldComputeTheFirstKeptDateInTheSitesTimezone() {
        // GIVEN 2026-12-31 23:30 UTC, already 2027-01-01 in Berlin
        final Clock clock = Clock.fixed(Instant.parse("2026-12-31T23:30:00Z"), ZoneOffset.UTC);
        final UUID berlin = site(1);
        jdbc.update("UPDATE sites SET timezone = 'Europe/Berlin' WHERE id = ?", berlin);
        final UUID utc = site(6);
        final UUID unknownZone = site(12);
        jdbc.update("UPDATE sites SET timezone = 'Mars/Olympus' WHERE id = ?", unknownZone);
        final UUID keepsAll = site(24);

        // WHEN
        final List<RetentionEnforcement.Cutoff> cutoffs =
                new RetentionEnforcement(jdbc, clickHouseSource, clock).cutoffs().stream()
                        .filter(cutoff -> List.of(berlin, utc, unknownZone, keepsAll).contains(cutoff.siteId()))
                        .toList();

        // THEN
        assertThat(cutoffs).containsExactlyInAnyOrder(
                new RetentionEnforcement.Cutoff(berlin, LocalDate.parse("2026-12-01")),
                new RetentionEnforcement.Cutoff(utc, LocalDate.parse("2026-06-30")),
                new RetentionEnforcement.Cutoff(unknownZone, LocalDate.parse("2025-12-31")));
    }

    @Test
    void shouldCoverEveryClickHouseTableWithSiteDataByDate() {
        // WHEN
        final List<String> tables = clickHouse.queryForList("""
                SELECT table FROM system.columns
                WHERE database = currentDatabase() AND name IN ('site_id', 'local_date')
                GROUP BY table HAVING count() = 2 ORDER BY table""", String.class);

        // THEN a new table with site data by local date must be added to the retention job (ADR 015)
        assertThat(tables).containsExactlyInAnyOrderElementsOf(RetentionEnforcement.TABLES);
    }

    @Test
    void shouldEnqueueOneRunPerDay() {
        // WHEN
        final UUID first = scheduling.schedule();
        final UUID second = scheduling.schedule();

        // THEN
        assertThat(second).isEqualTo(first);
        assertThat(queue.find(first).orElseThrow().type()).isEqualTo(RetentionEnforcement.TYPE);
        assertThat(jdbc.queryForObject("SELECT key FROM jobs WHERE id = ?", String.class, first))
                .isEqualTo(RetentionScheduling.KEY_PREFIX + LocalDate.now(ZoneOffset.UTC));
    }

    private UUID site(final int retentionMonths) {
        return jdbc.queryForObject("""
                INSERT INTO sites (organization_id, name, timezone, retention_months) VALUES (?, 'Shop ' || gen_random_uuid(), 'UTC', ?)
                RETURNING id""", UUID.class, organization, retentionMonths);
    }

    /** One row of the site on the date in every table. */
    private void rows(final UUID site, final LocalDate date) {
        final String now = TIMESTAMP.format(Instant.now());
        clickHouse.update("""
                INSERT INTO events (site_id, environment, local_date, timestamp, received_at, event_id, name, is_bot,
                    validation_status, ingest_version)
                VALUES (?, 'production', ?, ?, ?, ?, 'pageview', false, 'valid', 'test')
                """, site.toString(), date.toString(), now, now, UUID.randomUUID().toString());
        clickHouse.update("""
                INSERT INTO import_staging (site_id, environment, local_date, timestamp, received_at, event_id, name,
                    is_bot, validation_status, ingest_version, import_id)
                VALUES (?, 'production', ?, ?, ?, ?, 'pageview', false, 'valid', 'import-csv', ?)
                """, site.toString(), date.toString(), now, now, UUID.randomUUID().toString(),
                UUID.randomUUID().toString());
        for (final String table : List.of("events_daily", "events_daily_staging")) {
            clickHouse.update("INSERT INTO " + table + " SELECT toDate(?), toUUID(?), 'production', 'pageview', 1,"
                    + " uniqExactState(toUInt64(1))", date.toString(), site.toString());
        }
        for (final String table : List.of("sessions", "sessions_staging")) {
            clickHouse.update("INSERT INTO " + table + " (local_date, site_id, environment, visitor_id, started_at,"
                    + " ended_at, events, pageviews) VALUES (toDate(?), toUUID(?), 'production', 1, now64(3),"
                    + " now64(3), 1, 1)", date.toString(), site.toString());
        }
        for (final String table : List.of("breakdowns_daily", "breakdowns_daily_staging")) {
            clickHouse.update("INSERT INTO " + table + " (local_date, site_id, environment, dimension, value, visitors,"
                    + " pageviews) VALUES (toDate(?), toUUID(?), 'production', 'page', '/', 1, 1)",
                    date.toString(), site.toString());
        }
        for (final String table : List.of("pages_daily", "pages_daily_staging")) {
            clickHouse.update("INSERT INTO " + table + " (local_date, site_id, environment, page, entries, pageviews)"
                    + " VALUES (toDate(?), toUUID(?), 'production', '/', 1, 1)", date.toString(), site.toString());
        }
    }

    private long count(final String table, final UUID site, final String condition) {
        final Long count = clickHouse.queryForObject("SELECT count() FROM " + table
                + " WHERE site_id = toUUID(?) AND " + condition, Long.class, site.toString());
        return count == null ? 0 : count;
    }

    private void awaitMutations() {
        final long deadline = System.nanoTime() + WAIT.toNanos();
        while (Boolean.TRUE.equals(clickHouse.queryForObject("""
                SELECT count() > 0 FROM system.mutations
                WHERE database = currentDatabase() AND NOT is_done AND latest_fail_reason = ''""", Boolean.class))) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("ClickHouse mutations did not finish");
            }
            try {
                Thread.sleep(100);
            } catch (final InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new AssertionError(exception);
            }
        }
    }
}
