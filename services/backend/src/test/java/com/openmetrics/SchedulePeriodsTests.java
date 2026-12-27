package com.openmetrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class SchedulePeriodsTests {

    @ParameterizedTest
    @CsvSource({
            "daily, 2026-03-04, 2026-03-03, 2026-03-03",
            "weekly, 2026-03-02, 2026-02-23, 2026-03-01",
            "weekly, 2026-03-04, 2026-02-23, 2026-03-01",
            "monthly, 2026-03-01, 2026-02-01, 2026-02-28",
            "monthly, 2024-03-01, 2024-02-01, 2024-02-29",
            "monthly, 2026-01-01, 2025-12-01, 2025-12-31"})
    void shouldExportThePeriodThatEndedBeforeTheRun(final String frequency, final LocalDate run,
            final LocalDate from, final LocalDate to) {
        // WHEN
        final SchedulePeriods.Period period = SchedulePeriods.exportedOn(frequency, run);

        // THEN
        assertThat(period).isEqualTo(new SchedulePeriods.Period(from, to));
    }

    @ParameterizedTest
    @CsvSource({
            "daily, UTC, 2026-03-04T05:00:00Z, 2026-03-05T06:00:00Z",
            "daily, UTC, 2026-03-04T23:59:00Z, 2026-03-05T06:00:00Z",
            "weekly, UTC, 2026-03-04T12:00:00Z, 2026-03-09T06:00:00Z",
            "weekly, UTC, 2026-03-08T23:00:00Z, 2026-03-09T06:00:00Z",
            "monthly, UTC, 2026-02-10T12:00:00Z, 2026-03-01T06:00:00Z",
            "monthly, UTC, 2026-12-31T12:00:00Z, 2027-01-01T06:00:00Z",
            "daily, Europe/Berlin, 2026-03-04T23:30:00Z, 2026-03-06T05:00:00Z",
            "daily, Europe/Berlin, 2026-03-28T12:00:00Z, 2026-03-29T04:00:00Z",
            "daily, America/New_York, 2026-03-05T02:00:00Z, 2026-03-05T11:00:00Z"})
    void shouldRunAtSixLocalTimeTheDayAfterThePeriodEnds(final String frequency, final ZoneId zone,
            final Instant now, final Instant next) {
        // WHEN
        final Instant run = SchedulePeriods.nextRun(frequency, zone, now);

        // THEN
        assertThat(run).isEqualTo(next);
    }

    @Test
    void shouldExportAPeriodThatHasEndedOnEveryRun() {
        // GIVEN every run of a year, in a timezone with daylight saving time
        final ZoneId zone = ZoneId.of("Europe/Berlin");
        for (final String frequency : new String[] {"daily", "weekly", "monthly"}) {
            Instant now = Instant.parse("2026-01-01T00:00:00Z");
            for (int i = 0; i < 400 && now.isBefore(Instant.parse("2027-01-01T00:00:00Z")); i++) {
                // WHEN
                final Instant run = SchedulePeriods.nextRun(frequency, zone, now);
                final SchedulePeriods.Period period = SchedulePeriods.exportedOn(frequency, LocalDate.ofInstant(run, zone));

                // THEN the run is later, and exports a whole period that ended the day before it
                assertThat(run).as("%s after %s", frequency, now).isAfter(now);
                assertThat(period.to()).isEqualTo(LocalDate.ofInstant(run, zone).minusDays(1));
                assertThat(SchedulePeriods.containing(frequency, period.from())).isEqualTo(period);
                assertThat(period.from()).isAfter(LocalDate.ofInstant(now, zone).minusDays(32));
                now = run;
            }
        }
    }

    @Test
    void shouldRefuseAnUnknownFrequency() {
        assertThatIllegalArgumentException().isThrownBy(() -> SchedulePeriods.containing("hourly", LocalDate.now()));
    }
}
