package com.openmetrics.stats;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.stats.AlertRuleRepository.Type;
import java.util.Optional;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** When a traffic rule fires ({@link AlertChecks#fired}): the day against the mean of the seven days before. */
class AlertChecksTests {

    @ParameterizedTest(name = "{0}: {1} against {2} in 7 days, {3}% -> {4}")
    @CsvSource(nullValues = "none", value = {
        // A mean of 20: 10 is 50% down.
        "TRAFFIC_DROP,  10, 140, 50, -50",
        "TRAFFIC_DROP,  11, 140, 50, none",
        "TRAFFIC_DROP,   0, 140, 100, -100",
        // A mean of 20: 30 is 50% up.
        "TRAFFIC_SPIKE, 30, 140, 50, 50",
        "TRAFFIC_SPIKE, 29, 140, 50, none",
        "TRAFFIC_SPIKE, 200, 140, 900, 900",
        // A drop is no spike, and a spike no drop.
        "TRAFFIC_SPIKE, 10, 140, 50, none",
        "TRAFFIC_DROP,  30, 140, 50, none",
        // A mean of 10 is compared; below it is too small.
        "TRAFFIC_DROP,   0,  70, 50, -100",
        "TRAFFIC_DROP,   0,  69, 50, none",
        "TRAFFIC_SPIKE, 1000, 69, 50, none",
        // The mean is not rounded: 143 / 7 = 20.43, so 30 is 46.8% up.
        "TRAFFIC_SPIKE, 30, 143, 47, none",
        "TRAFFIC_SPIKE, 30, 143, 46, 46"})
    void shouldFireAtTheThresholdOnTheMean(final Type type, final long value, final long total, final int threshold,
            final Long change) {
        // WHEN
        final Optional<Long> fired = AlertChecks.fired(type, value, total, threshold);

        // THEN
        assertThat(fired).as("change").isEqualTo(Optional.ofNullable(change));
    }
}
