package com.openmetrics.stats;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.api.model.Installation;
import com.openmetrics.api.model.Installation.StatusEnum;
import com.openmetrics.stats.InstallationStatus.Received;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class InstallationControllerTests {

    private static final Instant NOW = Instant.parse("2026-12-18T10:00:00Z");

    @Test
    void shouldPreferTheRecordedFirstEventToTheEarliestStoredOne() {
        // GIVEN
        final Instant recorded = NOW.minusSeconds(3600);
        final Received received = new Received(4, NOW.minusSeconds(60), NOW.minusSeconds(10), 4);

        // WHEN
        final Installation installation = InstallationController.installation(received, recorded, NOW);

        // THEN
        assertThat(installation.status()).as("status").isEqualTo(StatusEnum.RECEIVING);
        assertThat(installation.firstEventAt()).as("first event").isEqualTo(recorded.atOffset(ZoneOffset.UTC));
    }

    @Test
    void shouldUseTheEarliestStoredEventUntilTheFirstIsRecorded() {
        // GIVEN
        final Received received = new Received(1, NOW.minusSeconds(5), NOW.minusSeconds(5), 1);

        // WHEN
        final Installation installation = InstallationController.installation(received, null, NOW);

        // THEN
        assertThat(installation.firstEventAt()).as("first event").isEqualTo(NOW.minusSeconds(5).atOffset(ZoneOffset.UTC));
    }

    @Test
    void shouldNotWaitForEventsOnceAFirstEventIsRecordedEvenIfTheEventsAreGone() {
        // GIVEN events past the retention period
        final Received received = new Received(0, null, null, 0);

        // WHEN
        final Installation installation = InstallationController.installation(received, NOW.minusSeconds(86_400 * 400L), NOW);

        // THEN
        assertThat(installation.status()).as("status").isEqualTo(StatusEnum.NO_RECENT_EVENTS);
    }

    @Test
    void shouldWaitForEventsWithoutAnyEvent() {
        assertThat(InstallationController.installation(new Received(0, null, null, 0), null, NOW).status())
                .as("status").isEqualTo(StatusEnum.WAITING_FOR_EVENTS);
    }
}
