package com.openmetrics.ingest;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

/** {@link RecentEvents}: the duplicate window per environment, and the count of stored events per site. */
class RecentEventsTests {

    private final AtomicLong nanos = new AtomicLong();

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();

    private final RecentEvents recent = new RecentEvents(meters, nanos::get);

    private static final EventSource SOURCE = new EventSource(UUID.randomUUID(), UUID.randomUUID(),
            UUID.randomUUID(), "production", "UTC");

    private static ValidatedEvent event(final UUID id) {
        return new ValidatedEvent(id, "signup", null, null, Instant.now(), Instant.now(), null, null,
                ValidatedEvent.Properties.NONE, false);
    }

    private double count(final EventSource source) {
        return meters.get(RecentEvents.METRIC).tag("site", source.siteId().toString()).counter().count();
    }

    @Test
    void shouldLeaveOutEventsStoredWithinTheWindowAndRepeatsInARequest() {
        // GIVEN
        final ValidatedEvent stored = event(UUID.randomUUID());
        final ValidatedEvent fresh = event(UUID.randomUUID());
        recent.stored(SOURCE, List.of(stored));

        // WHEN / THEN
        assertThat(recent.unseen(SOURCE, List.of(stored, fresh, fresh))).containsExactly(fresh);
    }

    @Test
    void shouldForgetEventsAfterFifteenMinutes() {
        // GIVEN
        final ValidatedEvent stored = event(UUID.randomUUID());
        recent.stored(SOURCE, List.of(stored));

        // WHEN / THEN
        nanos.addAndGet(Duration.ofMinutes(15).minusSeconds(1).toNanos());
        assertThat(recent.unseen(SOURCE, List.of(stored))).as("within the window").isEmpty();
        nanos.addAndGet(Duration.ofSeconds(2).toNanos());
        assertThat(recent.unseen(SOURCE, List.of(stored))).as("after the window").containsExactly(stored);
    }

    @Test
    void shouldKeepTheIdsOfEachEnvironmentApart() {
        // GIVEN: another site sends an id this site already stored
        final ValidatedEvent stored = event(UUID.randomUUID());
        recent.stored(SOURCE, List.of(stored));
        final EventSource other = new EventSource(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                "production", "UTC");

        // WHEN / THEN
        assertThat(recent.unseen(other, List.of(stored))).containsExactly(stored);
    }

    @Test
    void shouldCountStoredEventsPerSite() {
        // GIVEN
        final EventSource other = new EventSource(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                "production", "UTC");

        // WHEN
        recent.stored(SOURCE, List.of(event(UUID.randomUUID()), event(UUID.randomUUID())));
        recent.stored(SOURCE, List.of(event(UUID.randomUUID())));
        recent.stored(other, List.of(event(UUID.randomUUID())));

        // THEN
        assertThat(count(SOURCE)).isEqualTo(3);
        assertThat(count(other)).isEqualTo(1);
    }
}
