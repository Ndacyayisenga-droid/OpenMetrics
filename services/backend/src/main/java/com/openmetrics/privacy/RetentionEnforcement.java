package com.openmetrics.privacy;

import com.openmetrics.ClickHouse;
import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.jobs.Job;
import com.openmetrics.jobs.JobHandler;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Deletes each site's data that is older than its retention period (docs/ARCHITECTURE.md section 9.1, P4): the job
 * {@value #TYPE}, enqueued once a day by {@link RetentionScheduling}. The stats queries hide that data from the moment
 * the retention period is lowered; this job removes it from ClickHouse.
 *
 * <p>A site's first kept date is its current local date minus its retention period, as the stats queries compute it.
 * Only sites that keep less than the default (24 months, which the table TTLs enforce) are checked, and only tables
 * that hold expired rows of those sites get one {@code DELETE} mutation, covering all such sites, because a mutation
 * rewrites the table's data parts. While a retention mutation of an earlier run is still running, the run does
 * nothing; the next day's run finds what is left. Retention expiry is not a deletion request: each run is logged with
 * what it removed, not recorded per site (section 9.1).
 */
@Component
@OnlyInRoles(Role.WORKER)
class RetentionEnforcement implements JobHandler {

    static final String TYPE = "retention-enforcement";

    /** Every ClickHouse table with site data by local date; the diagnostics keep only 14 days, less than any period. */
    static final List<String> TABLES = List.of("events", "events_daily", "events_daily_staging", "sessions",
            "sessions_staging", "pages_daily", "pages_daily_staging", "breakdowns_daily",
            "breakdowns_daily_staging", "import_staging");

    /** How long data is kept at most, and by default. */
    static final int DEFAULT_MONTHS = 24;

    private static final Logger LOG = LoggerFactory.getLogger(RetentionEnforcement.class);

    private final JdbcTemplate jdbc;

    private final JdbcTemplate clickHouse;

    private final Clock clock;

    @Autowired
    RetentionEnforcement(final JdbcTemplate jdbc, @ClickHouse final DataSource clickHouse) {
        this(jdbc, clickHouse, Clock.systemUTC());
    }

    RetentionEnforcement(final JdbcTemplate jdbc, final DataSource clickHouse, final Clock clock) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
        this.clickHouse = new JdbcTemplate(Objects.requireNonNull(clickHouse, "clickHouse must not be null"));
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public void handle(final Job job) {
        final Result result = enforce();
        LOG.info("Retention enforcement: {} sites with a shorter retention, {} expired rows in {} tables deleted{}",
                result.sites(), result.rows(), result.tables(), result.skipped() ? " (skipped: still running)" : "");
    }

    /**
     * Deletes the expired data of every site with a retention period shorter than the default.
     *
     * @return what was done
     */
    Result enforce() {
        final List<Cutoff> cutoffs = cutoffs();
        if (cutoffs.isEmpty()) {
            return new Result(0, 0, 0, false);
        }
        if (running()) {
            return new Result(cutoffs.size(), 0, 0, true);
        }
        long rows = 0;
        int tables = 0;
        for (final String table : TABLES) {
            final List<Cutoff> expired = new ArrayList<>();
            long tableRows = 0;
            for (final Cutoff cutoff : cutoffs) {
                final Long count = clickHouse.queryForObject(
                        "SELECT count() FROM " + table + " WHERE site_id = toUUID(?) AND local_date < toDate(?)",
                        Long.class, cutoff.siteId().toString(), cutoff.firstKept().toString());
                if (count != null && count > 0) {
                    expired.add(cutoff);
                    tableRows += count;
                }
            }
            if (!expired.isEmpty()) {
                // Literals, not parameters: ALTER statements take no bound values. A UUID's and a LocalDate's
                // toString() are only hex digits, digits and dashes, so nothing from outside reaches the statement.
                clickHouse.execute("ALTER TABLE " + table + " DELETE WHERE " + expired.stream()
                        .map(cutoff -> "(site_id = toUUID('" + cutoff.siteId() + "') AND local_date < toDate('"
                                + cutoff.firstKept() + "'))")
                        .collect(Collectors.joining(" OR ")));
                rows += tableRows;
                tables++;
            }
        }
        return new Result(cutoffs.size(), rows, tables, false);
    }

    /** The first kept date of every active site that keeps less than the default. */
    List<Cutoff> cutoffs() {
        return jdbc.query("""
                SELECT id, timezone, retention_months FROM sites
                WHERE status = 'active' AND retention_months < ?
                ORDER BY id""", (row, number) -> new Cutoff(row.getObject("id", UUID.class),
                LocalDate.now(clock.withZone(zone(row.getString("timezone"))))
                        .minusMonths(row.getInt("retention_months"))), DEFAULT_MONTHS);
    }

    /** Whether a retention mutation (a {@code DELETE} by {@code local_date}) is still running on a site table. */
    private boolean running() {
        return Boolean.TRUE.equals(clickHouse.queryForObject("""
                SELECT count() > 0 FROM system.mutations
                WHERE database = currentDatabase() AND table IN (%s)
                  AND NOT is_done AND latest_fail_reason = '' AND position(command, 'local_date <') > 0
                """.formatted(TABLES.stream().map(table -> "'" + table + "'").collect(Collectors.joining(", "))),
                Boolean.class));
    }

    private static ZoneId zone(final String timezone) {
        try {
            return ZoneId.of(timezone);
        } catch (final DateTimeException exception) {
            return ZoneOffset.UTC;
        }
    }

    /**
     * A site and the first local date it keeps.
     *
     * @param siteId the site
     * @param firstKept the first local date it keeps; older rows are expired
     */
    record Cutoff(UUID siteId, LocalDate firstKept) {
    }

    /**
     * What a run did.
     *
     * @param sites the sites with a retention period shorter than the default
     * @param rows the expired rows it deleted
     * @param tables the tables it started a mutation on
     * @param skipped whether it did nothing because a mutation of an earlier run was still running
     */
    record Result(int sites, long rows, int tables, boolean skipped) {
    }
}
