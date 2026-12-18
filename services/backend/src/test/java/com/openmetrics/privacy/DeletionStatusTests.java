package com.openmetrics.privacy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** The deletion lifecycle's transitions (docs/ARCHITECTURE.md section 9.2), for every pair of states. */
class DeletionStatusTests {

    private static final Map<DeletionStatus, Set<DeletionStatus>> ALLOWED = Map.of(
            DeletionStatus.REQUESTED, EnumSet.of(DeletionStatus.SCHEDULED, DeletionStatus.CANCELLED),
            DeletionStatus.SCHEDULED, EnumSet.of(DeletionStatus.RUNNING, DeletionStatus.CANCELLED),
            DeletionStatus.RUNNING, EnumSet.of(DeletionStatus.VERIFYING, DeletionStatus.FAILED),
            DeletionStatus.VERIFYING, EnumSet.of(DeletionStatus.COMPLETED, DeletionStatus.FAILED),
            DeletionStatus.FAILED, EnumSet.of(DeletionStatus.RUNNING),
            DeletionStatus.COMPLETED, EnumSet.noneOf(DeletionStatus.class),
            DeletionStatus.CANCELLED, EnumSet.noneOf(DeletionStatus.class));

    @ParameterizedTest
    @EnumSource(DeletionStatus.class)
    void shouldAllowExactlyTheLifecyclesTransitions(final DeletionStatus from) {
        for (final DeletionStatus to : DeletionStatus.values()) {
            assertThat(from.canMoveTo(to)).as("%s → %s", from, to).isEqualTo(ALLOWED.get(from).contains(to));
        }
    }

    @Test
    void shouldCancelOnlyBeforeRunning() {
        assertThat(Arrays.stream(DeletionStatus.values()).filter(status -> status.canMoveTo(DeletionStatus.CANCELLED)))
                .as("states that can be cancelled")
                .containsExactlyInAnyOrder(DeletionStatus.REQUESTED, DeletionStatus.SCHEDULED);
    }

    @ParameterizedTest
    @EnumSource(DeletionStatus.class)
    void shouldReadBackItsStoredValue(final DeletionStatus status) {
        assertThat(DeletionStatus.of(status.stored())).as("status of %s", status.stored()).isEqualTo(status);
        assertThat(status.stored()).as("stored value").isEqualTo(status.name().toLowerCase(java.util.Locale.ROOT));
    }

    @Test
    void shouldRejectAnUnknownStoredValue() {
        assertThatThrownBy(() -> DeletionStatus.of("deleted")).isInstanceOf(IllegalArgumentException.class);
    }
}
