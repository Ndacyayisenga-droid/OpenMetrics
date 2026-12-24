package com.openmetrics.stats;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The windows and minutes of the live activity ({@code stats/live}). */
class LiveWindowTests {

    private static final Instant AS_OF = Instant.parse("2026-12-17T10:29:42.315Z");

    @Test
    void shouldStartThirtyMinutesBeforeTheEndOfTheRunningMinute() {
        // THEN: 10:00 to 10:29, the running minute included
        assertThat(StatsController.firstRecentMinute(AS_OF)).isEqualTo(Instant.parse("2026-12-17T10:00:00Z"));
    }

    @Test
    void shouldIncludeAnEventAtTheFirstInstantOfTheFirstMinute() {
        // GIVEN: the queries count events after the window's start
        final Instant first = Instant.parse("2026-12-17T10:00:00Z");

        // WHEN
        final Instant start = StatsController.recentWindowStart(AS_OF);

        // THEN: an event at 10:00:00.000 is after it, one at 09:59:59.999 is not
        assertThat(first).as("first instant").isAfter(start);
        assertThat(first.minusMillis(1)).as("last instant before").isEqualTo(start);
    }

    @Test
    void shouldFillTheMinutesWithoutEventsWithZeros() {
        // GIVEN: events in the first and the fifth minute
        final Instant first = StatsController.firstRecentMinute(AS_OF);
        final List<StatsRepository.LiveMinute> rows = List.of(new StatsRepository.LiveMinute(first, 3, 2),
                new StatsRepository.LiveMinute(first.plusSeconds(240), 1, 1));

        // WHEN
        final List<StatsRepository.LiveMinute> minutes = StatsController.minutes(first, rows);

        // THEN
        assertThat(minutes).hasSize(StatsController.RECENT_MINUTES);
        assertThat(minutes.get(0)).isEqualTo(rows.get(0));
        assertThat(minutes.get(1)).isEqualTo(new StatsRepository.LiveMinute(first.plusSeconds(60), 0, 0));
        assertThat(minutes.get(4)).isEqualTo(rows.get(1));
        assertThat(minutes.get(29).start()).isEqualTo(Instant.parse("2026-12-17T10:29:00Z"));
    }
}
