package com.openmetrics.usage;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Reads the usage ledger {@code usage_daily} for the usage API: per day and per site, metered and adjustment rows
 * summed, every environment included.
 */
@Repository
@OnlyInRoles(Role.APP)
class UsageLedger {

    /** A day's or a site's counts; billable events may be negative only through adjustments. */
    record Counts(long billable, long duplicates, long rejected) {
    }

    /**
     * Usage on one UTC day.
     *
     * @param day the day
     * @param counts its counts
     */
    record Day(LocalDate day, Counts counts) {
    }

    /**
     * Usage of one site.
     *
     * @param siteId the site
     * @param name its name, or null if it has been deleted
     * @param counts its counts
     */
    record Site(UUID siteId, @Nullable String name, Counts counts) {
    }

    private final JdbcTemplate jdbc;

    UsageLedger(final JdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
    }

    /** The organization's days with ledger rows from {@code from} to {@code through}, oldest first. */
    List<Day> days(final UUID organizationId, final LocalDate from, final LocalDate through) {
        return jdbc.query("""
                SELECT day, sum(billable_events), sum(duplicate_events), sum(rejected_events) FROM usage_daily
                WHERE organization_id = ? AND day BETWEEN ? AND ?
                GROUP BY day ORDER BY day
                """, (row, number) -> new Day(row.getObject(1, LocalDate.class), counts(row.getLong(2),
                row.getLong(3), row.getLong(4))), organizationId, Date.valueOf(from), Date.valueOf(through));
    }

    /** The organization's sites with ledger rows from {@code from} to {@code through}, most billable events first. */
    List<Site> sites(final UUID organizationId, final LocalDate from, final LocalDate through) {
        return jdbc.query("""
                SELECT u.site_id, s.name, sum(u.billable_events) AS billable, sum(u.duplicate_events),
                    sum(u.rejected_events)
                FROM usage_daily u LEFT JOIN sites s ON s.id = u.site_id
                WHERE u.organization_id = ? AND u.day BETWEEN ? AND ?
                GROUP BY u.site_id, s.name ORDER BY billable DESC, u.site_id
                """, (row, number) -> new Site(row.getObject(1, UUID.class), row.getString(2), counts(row.getLong(3),
                row.getLong(4), row.getLong(5))), organizationId, Date.valueOf(from), Date.valueOf(through));
    }

    private static Counts counts(final long billable, final long duplicates, final long rejected) {
        return new Counts(billable, duplicates, rejected);
    }
}
