package com.openmetrics.usage;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

/** {@link UsageMetering}'s rules without databases: when a UTC day is closed, and when counts deviate. */
class UsageMeteringTests {

    @Test
    void shouldCloseADayThreeHoursAfterItEnds() {
        assertThat(UsageMetering.lastClosedDay(Instant.parse("2026-12-18T02:59:59Z")))
                .isEqualTo(LocalDate.parse("2026-12-16"));
        assertThat(UsageMetering.lastClosedDay(Instant.parse("2026-12-18T03:00:00Z")))
                .isEqualTo(LocalDate.parse("2026-12-17"));
    }

    @Test
    void shouldDeviateAboveHalfAPercentOfTheLargerCount() {
        assertThat(UsageMetering.deviates(0, 0)).as("no events").isFalse();
        assertThat(UsageMetering.deviates(1000, 995)).as("0.5%").isFalse();
        assertThat(UsageMetering.deviates(1000, 994)).as("0.6%").isTrue();
        assertThat(UsageMetering.deviates(994, 1000)).as("0.6% the other way").isTrue();
        assertThat(UsageMetering.deviates(1, 0)).as("ingest counted nothing").isTrue();
        assertThat(UsageMetering.deviates(0, 1)).as("ClickHouse holds nothing").isTrue();
    }
}
