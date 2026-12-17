package com.openmetrics.stats;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class DailyRollupTests {

    @ParameterizedTest
    @CsvSource({
        // 2026-12-16 ends last at UTC-12, at 2026-12-17T12:00Z.
        "2026-12-17T11:59:59Z, 2026-12-15",
        "2026-12-17T12:00:00Z, 2026-12-16",
        "2026-12-17T23:59:59Z, 2026-12-16",
        "2026-12-18T00:00:00Z, 2026-12-16"})
    void shouldBuildOnlyDaysThatHaveEndedInEveryTimezone(final Instant now, final LocalDate expected) {
        assertThat(DailyRollup.lastClosedDay(now)).isEqualTo(expected);
    }
}
