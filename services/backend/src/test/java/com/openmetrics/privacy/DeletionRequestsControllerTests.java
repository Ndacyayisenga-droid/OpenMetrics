package com.openmetrics.privacy;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** How long a deletion request stays readable: while it is open, and for 90 days after it ended. */
class DeletionRequestsControllerTests {

    private static final Instant NOW = Instant.parse("2026-12-19T12:00:00Z");

    private static DeletionRequest request(final DeletionStatus status, final Instant completedAt,
            final Instant cancelledAt) {
        return new DeletionRequest(UUID.randomUUID(), "site", UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), status,
                NOW.minus(Duration.ofDays(200)), NOW.minus(Duration.ofDays(193)), completedAt, cancelledAt);
    }

    @Test
    void shouldShowAnOpenRequest() {
        assertThat(DeletionRequestsController.visible(request(DeletionStatus.RUNNING, null, null), NOW))
                .as("running").isTrue();
    }

    @Test
    void shouldShowAnEndedRequestFor90Days() {
        final Instant justInside = NOW.minus(Duration.ofDays(90)).plusSeconds(1);
        final Instant ninetyDaysAgo = NOW.minus(Duration.ofDays(90));
        assertThat(DeletionRequestsController.visible(request(DeletionStatus.COMPLETED, justInside, null), NOW))
                .as("completed just under 90 days ago").isTrue();
        assertThat(DeletionRequestsController.visible(request(DeletionStatus.COMPLETED, ninetyDaysAgo, null), NOW))
                .as("completed 90 days ago").isFalse();
        assertThat(DeletionRequestsController.visible(request(DeletionStatus.CANCELLED, null, justInside), NOW))
                .as("cancelled just under 90 days ago").isTrue();
        assertThat(DeletionRequestsController.visible(request(DeletionStatus.CANCELLED, null, ninetyDaysAgo), NOW))
                .as("cancelled 90 days ago").isFalse();
    }
}
