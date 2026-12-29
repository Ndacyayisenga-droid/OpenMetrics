package com.openmetrics.usage;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import java.sql.Date;
import java.time.YearMonth;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * An organization's billable events in production in a calendar month, read from the metered ledger
 * ({@code usage_daily}). The billing module uses it to name the plan that fits an organization's usage.
 */
@Service
@OnlyInRoles({Role.APP, Role.WORKER})
public class MonthlyUsage {

    private final JdbcTemplate jdbc;

    MonthlyUsage(final JdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
    }

    /**
     * The billable events the organization's sites recorded in production in a month, as far as it is metered.
     *
     * @param organizationId the organization
     * @param month the month
     * @return the events, 0 if none
     */
    public long productionEvents(final UUID organizationId, final YearMonth month) {
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        Objects.requireNonNull(month, "month must not be null");
        final Long events = jdbc.queryForObject("""
                SELECT coalesce(sum(billable_events), 0) FROM usage_daily
                WHERE organization_id = ? AND environment = ? AND day BETWEEN ? AND ?
                """, Long.class, organizationId, UsagePeriods.PRODUCTION, Date.valueOf(month.atDay(1)),
                Date.valueOf(month.atEndOfMonth()));
        return Math.max(0, events == null ? 0 : events);
    }
}
