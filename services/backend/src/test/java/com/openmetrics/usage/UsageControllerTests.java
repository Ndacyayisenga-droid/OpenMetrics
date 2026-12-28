package com.openmetrics.usage;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.api.model.Usage;
import com.openmetrics.api.model.UsageCounts;
import com.openmetrics.api.model.UsageDaysInner;
import com.openmetrics.api.model.UsagePeriod;
import com.openmetrics.plans.Plan;
import java.util.Map;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/** {@link UsageController#usage}: the contract's usage from the ledger's days and sites. */
class UsageControllerTests {

    private static final UUID ORGANIZATION = UUID.fromString("0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80");

    private static final LocalDate FROM = LocalDate.parse("2026-12-01");

    private static final UsagePeriod PERIOD = UsageController.period(new UsagePeriods.Period(FROM,
            LocalDate.parse("2026-12-31"), null, new Plan("early_access", "Early access", Map.of()), 0, 0, null, null,
            null));

    private static Usage usage(final UUID organizationId, final LocalDate from, final LocalDate to,
            final @Nullable LocalDate through, final List<UsageLedger.Day> days, final List<UsageLedger.Site> sites) {
        return UsageController.usage(organizationId, from, to, through, days, sites, PERIOD);
    }

    @Test
    void shouldIncludeTheCurrentPeriod() {
        // WHEN
        final UsagePeriod period = UsageController.period(new UsagePeriods.Period(FROM, LocalDate.parse("2026-12-31"),
                LocalDate.parse("2026-12-02"), new Plan("team", "Team", Map.of()), 18000, 2110, 100000L, null,
                279000L));

        // THEN
        assertThat(period.plan().id()).as("plan").isEqualTo("team");
        assertThat(period.plan().name()).as("plan name").isEqualTo("Team");
        assertThat(period).as("period").extracting(UsagePeriod::startsOn, UsagePeriod::endsOn,
                UsagePeriod::completeThrough, UsagePeriod::productionEvents, UsagePeriod::nonProductionEvents,
                UsagePeriod::productionAllowance, UsagePeriod::nonProductionAllowance, UsagePeriod::productionForecast)
                .containsExactly(FROM, LocalDate.parse("2026-12-31"), LocalDate.parse("2026-12-02"), 18000L, 2110L,
                        100000L, null, 279000L);
        assertThat(usage(ORGANIZATION, FROM, FROM, null, List.of(), List.of()).currentPeriod()).as("in the usage")
                .isEqualTo(PERIOD);
    }

    @Test
    void shouldListEveryClosedDayAndSumThem() {
        // WHEN
        final Usage usage = usage(ORGANIZATION, FROM, LocalDate.parse("2026-12-31"),
                LocalDate.parse("2026-12-03"), List.of(
                        new UsageLedger.Day(FROM, new UsageLedger.Counts(10, 1, 2)),
                        new UsageLedger.Day(LocalDate.parse("2026-12-03"), new UsageLedger.Counts(5, 0, 1))),
                List.of());

        // THEN
        assertThat(usage.days()).containsExactly(new UsageDaysInner(10L, 1L, 2L, FROM),
                new UsageDaysInner(0L, 0L, 0L, LocalDate.parse("2026-12-02")),
                new UsageDaysInner(5L, 0L, 1L, LocalDate.parse("2026-12-03")));
        assertThat(usage.totals()).isEqualTo(new UsageCounts(15L, 1L, 3L));
        assertThat(usage.ledgerCompleteThrough()).isEqualTo(LocalDate.parse("2026-12-03"));
    }

    @Test
    void shouldShowADayThatAnAdjustmentTookBelowZeroAsZero() {
        // WHEN
        final Usage usage = usage(ORGANIZATION, FROM, FROM, FROM,
                List.of(new UsageLedger.Day(FROM, new UsageLedger.Counts(-3, 0, 0))), List.of());

        // THEN
        assertThat(usage.days()).containsExactly(new UsageDaysInner(0L, 0L, 0L, FROM));
        assertThat(usage.totals().billableEvents()).isZero();
    }

    @Test
    void shouldServeCountsBeyondTheRangeOf32BitIntegers() {
        // GIVEN more events in a day than a 32-bit integer holds (2,147,483,647)
        final long events = 3_000_000_000L;

        // WHEN
        final Usage usage = usage(ORGANIZATION, FROM, FROM, FROM,
                List.of(new UsageLedger.Day(FROM, new UsageLedger.Counts(events, 0, 0))), List.of());

        // THEN
        assertThat(usage.days()).containsExactly(new UsageDaysInner(events, 0L, 0L, FROM));
        assertThat(usage.totals().billableEvents()).isEqualTo(events);
    }

    @Test
    void shouldHaveNoDaysBeforeTheFirstClosedDay() {
        // WHEN
        final Usage usage = usage(ORGANIZATION, FROM, FROM, null, List.of(), List.of());

        // THEN
        assertThat(usage.days()).isEmpty();
        assertThat(usage.ledgerCompleteThrough()).isNull();
        assertThat(usage.totals()).isEqualTo(new UsageCounts(0L, 0L, 0L));
    }
}
