package com.openmetrics.usage;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.plans.Allowance;
import com.openmetrics.plans.Entitlements;
import com.openmetrics.plans.Feature;
import com.openmetrics.plans.Plan;
import com.openmetrics.plans.PlanInForce;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Billing periods summed from the usage ledger (docs/ARCHITECTURE.md section 11.3): the usage API's current period,
 * and the {@code usage_periods} rows the metering job writes after it meters the closed days.
 *
 * <p>A period is a calendar month in UTC. Its billable events are the sums of the ledger's metered and adjustment rows
 * on its closed days, for the {@code production} environment and for every other environment. Rejected and duplicate
 * events are not billable; deleted sites and events stay in the ledger; late events count on the day they were
 * received. The allowances come from {@link Entitlements}: each plan in force during the period counts for its share
 * of the days.
 */
@Component
@OnlyInRoles({Role.APP, Role.WORKER})
class UsagePeriods {

    /** The environment whose events count against the {@link Feature#EVENTS} allowance. */
    static final String PRODUCTION = "production";

    private static final Logger LOG = LoggerFactory.getLogger(UsagePeriods.class);

    /**
     * A billing period's usage.
     *
     * @param startsOn the first day
     * @param endsOn the last day, included
     * @param completeThrough the last closed day included, or null if none is closed yet
     * @param plan the plan in force on the day asked for
     * @param production billable events in production
     * @param nonProduction billable events in the other environments
     * @param productionAllowance the production allowance for the period, or null for no limit
     * @param nonProductionAllowance the other environments' allowance, or null for no limit
     * @param productionForecast production events at the current daily average, or null if no day is closed
     */
    record Period(LocalDate startsOn, LocalDate endsOn, @Nullable LocalDate completeThrough, Plan plan,
            long production, long nonProduction, @Nullable Long productionAllowance,
            @Nullable Long nonProductionAllowance, @Nullable Long productionForecast) {
    }

    private final JdbcTemplate jdbc;

    private final Entitlements entitlements;

    private final Clock clock;

    UsagePeriods(final JdbcTemplate jdbc, final Entitlements entitlements, final Clock clock) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
        this.entitlements = Objects.requireNonNull(entitlements, "entitlements must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /** The first day of the period that includes a day. */
    static LocalDate startOf(final LocalDate day) {
        return day.withDayOfMonth(1);
    }

    /** The last day of the period that starts on a day. */
    static LocalDate endOf(final LocalDate start) {
        return start.with(TemporalAdjusters.lastDayOfMonth());
    }

    /**
     * The usage of the period that includes a day.
     *
     * @param organizationId the organization
     * @param day a day of the period; its plan is the period's {@link Period#plan}
     * @param lastClosedDay the last day the ledger has closed
     * @return the period
     */
    Period period(final UUID organizationId, final LocalDate day, final LocalDate lastClosedDay) {
        final LocalDate start = startOf(day);
        final LocalDate end = endOf(start);
        final @Nullable LocalDate through = lastClosedDay.isBefore(start) ? null
                : lastClosedDay.isAfter(end) ? end : lastClosedDay;
        final List<PlanInForce> plans = entitlements.plansInForce(organizationId, start, end);
        final Plan plan = plans.stream().filter(inForce -> inForce.covers(day)).findFirst().orElseThrow().plan();
        long production = 0;
        long nonProduction = 0;
        if (through != null) {
            final long[] sums = jdbc.queryForObject("""
                    SELECT coalesce(sum(billable_events) FILTER (WHERE environment = ?), 0),
                           coalesce(sum(billable_events) FILTER (WHERE environment <> ?), 0)
                    FROM usage_daily WHERE organization_id = ? AND day BETWEEN ? AND ?
                    """, (row, number) -> new long[] {row.getLong(1), row.getLong(2)}, PRODUCTION, PRODUCTION,
                    organizationId, Date.valueOf(start), Date.valueOf(through));
            production = Math.max(0, Objects.requireNonNull(sums)[0]);
            nonProduction = Math.max(0, sums[1]);
        }
        final long days = ChronoUnit.DAYS.between(start, end) + 1;
        final @Nullable Long forecast = through == null ? null
                : rounded(production * days, ChronoUnit.DAYS.between(start, through) + 1);
        return new Period(start, end, through, plan, production, nonProduction,
                allowance(plans, Feature.EVENTS, days), allowance(plans, Feature.NON_PRODUCTION_EVENTS, days),
                forecast);
    }

    /**
     * A feature's allowance for a period: each plan's quantity for its share of the days, null if a plan in force has
     * no limit; a plan without the feature allows none.
     */
    static @Nullable Long allowance(final List<PlanInForce> plans, final Feature feature, final long days) {
        long weighted = 0;
        for (final PlanInForce inForce : plans) {
            final Allowance allowance = inForce.plan().allowance(feature);
            if (!allowance.included()) {
                continue;
            }
            final Long quantity = allowance.quantity();
            if (quantity == null) {
                return null;
            }
            weighted += quantity * (ChronoUnit.DAYS.between(inForce.from(), inForce.through()) + 1);
        }
        return rounded(weighted, days);
    }

    /** A quotient rounded half up. */
    private static long rounded(final long dividend, final long divisor) {
        return (dividend + divisor / 2) / divisor;
    }

    /**
     * Writes the periods that include the last metered days, for every organization with ledger rows in them, and
     * closes a period once its last day is metered. Closed periods are not written again.
     *
     * @param from the first day metered in this run
     * @param lastClosedDay the last day metered
     */
    void refresh(final LocalDate from, final LocalDate lastClosedDay) {
        int written = 0;
        for (LocalDate start = startOf(from); !start.isAfter(lastClosedDay); start = start.plusMonths(1)) {
            final LocalDate end = endOf(start);
            final LocalDate through = lastClosedDay.isAfter(end) ? end : lastClosedDay;
            final boolean closed = !lastClosedDay.isBefore(end);
            for (final UUID organizationId : jdbc.queryForList("""
                    SELECT DISTINCT organization_id FROM usage_daily WHERE day BETWEEN ? AND ?
                    """, UUID.class, Date.valueOf(start), Date.valueOf(through))) {
                written += write(organizationId, period(organizationId, through, lastClosedDay), closed);
            }
        }
        LOG.info("Usage periods through {}: {} written", lastClosedDay, written);
    }

    private int write(final UUID organizationId, final Period period, final boolean closed) {
        final Timestamp now = Timestamp.from(clock.instant());
        return jdbc.update("""
                INSERT INTO usage_periods (organization_id, starts_on, ends_on, complete_through, plan_id,
                    production_events, non_production_events, production_allowance, non_production_allowance,
                    closed_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (organization_id, starts_on) DO UPDATE SET
                    complete_through = excluded.complete_through, plan_id = excluded.plan_id,
                    production_events = excluded.production_events,
                    non_production_events = excluded.non_production_events,
                    production_allowance = excluded.production_allowance,
                    non_production_allowance = excluded.non_production_allowance,
                    closed_at = excluded.closed_at, updated_at = excluded.updated_at
                WHERE usage_periods.closed_at IS NULL
                """, organizationId, Date.valueOf(period.startsOn()), Date.valueOf(period.endsOn()),
                Date.valueOf(Objects.requireNonNull(period.completeThrough())), period.plan().id(),
                period.production(), period.nonProduction(), period.productionAllowance(),
                period.nonProductionAllowance(), closed ? now : null, now);
    }
}
