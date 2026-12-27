package com.openmetrics.diagnostics;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * The rule that flags a day with far more traffic than normal (contract {@code listTrafficSpikes}).
 *
 * <p>The expected events of a day are the larger of two medians over the days that have events: the median of the
 * {@value #BASELINE_DAYS} days before it, and the median of the same weekday in the {@value #BASELINE_WEEKS} weeks
 * before it. The weekday median keeps a busy weekday from being flagged against quiet weekends; medians keep an
 * earlier spike from raising the bar for the next one. A day is flagged when its events are at least
 * {@value #MIN_RATIO} times the expected events and at least {@value #MIN_EXCESS} more, so that small sites are not
 * flagged for a handful of visits. A day with events on fewer than {@value #MIN_BASELINE_DAYS} of the days before it
 * is not judged.
 */
final class TrafficSpikeRule {

    /** The days before a day whose median is expected. */
    static final int BASELINE_DAYS = 28;

    /** The weeks before a day whose same weekday's median is expected. */
    static final int BASELINE_WEEKS = 4;

    /** How many times the expected events a flagged day has at least. */
    static final int MIN_RATIO = 3;

    /** How many events more than expected a flagged day has at least. */
    static final long MIN_EXCESS = 100;

    /** How many of the days before a day must have events for it to be judged. */
    static final int MIN_BASELINE_DAYS = 7;

    private TrafficSpikeRule() {
    }

    /**
     * The expected events of a day, if it can be judged.
     *
     * @param day the day
     * @param events the events per local date; dates without events may be missing
     * @return the expected events, at least 1, or empty if too few days before it have events
     */
    static Optional<Long> expected(final LocalDate day, final Map<LocalDate, Long> events) {
        Objects.requireNonNull(day, "day must not be null");
        Objects.requireNonNull(events, "events must not be null");
        final List<Long> before = new ArrayList<>();
        for (int back = 1; back <= BASELINE_DAYS; back++) {
            final long count = events.getOrDefault(day.minusDays(back), 0L);
            if (count > 0) {
                before.add(count);
            }
        }
        if (before.size() < MIN_BASELINE_DAYS) {
            return Optional.empty();
        }
        final List<Long> weekdays = new ArrayList<>();
        for (int weeks = 1; weeks <= BASELINE_WEEKS; weeks++) {
            final long count = events.getOrDefault(day.minusWeeks(weeks), 0L);
            if (count > 0) {
                weekdays.add(count);
            }
        }
        final long expected = Math.max(median(before), weekdays.isEmpty() ? 0 : median(weekdays));
        return Optional.of(Math.max(1, expected));
    }

    /**
     * Whether a day's events are a spike against its expected events.
     *
     * @param events the day's events
     * @param expected the expected events
     * @return {@code true} if the day is flagged
     */
    static boolean isSpike(final long events, final long expected) {
        return events >= MIN_RATIO * expected && events - expected >= MIN_EXCESS;
    }

    /** The median, rounded half up; the list must not be empty. */
    private static long median(final List<Long> values) {
        final List<Long> sorted = values.stream().sorted().toList();
        final int middle = sorted.size() / 2;
        if (sorted.size() % 2 == 1) {
            return sorted.get(middle);
        }
        return Math.round((sorted.get(middle - 1) + sorted.get(middle)) / 2.0);
    }
}
