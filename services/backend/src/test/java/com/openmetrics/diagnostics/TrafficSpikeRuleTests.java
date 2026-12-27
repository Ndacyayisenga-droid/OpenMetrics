package com.openmetrics.diagnostics;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/** The rule that flags a day with far more traffic than normal. */
class TrafficSpikeRuleTests {

    /** A Wednesday. */
    private static final LocalDate DAY = LocalDate.of(2026, 12, 23);

    /** The events of the 60 days up to and including {@link #DAY}. */
    private static Map<LocalDate, Long> history(final Function<LocalDate, Long> events) {
        final Map<LocalDate, Long> history = new HashMap<>();
        for (int back = 0; back < 60; back++) {
            history.put(DAY.minusDays(back), events.apply(DAY.minusDays(back)));
        }
        return history;
    }

    /** The days of the last 30 that the rule flags. */
    private static List<LocalDate> flagged(final Map<LocalDate, Long> history) {
        return DAY.minusDays(29).datesUntil(DAY.plusDays(1)).filter(day -> {
            final Optional<Long> expected = TrafficSpikeRule.expected(day, history);
            return expected.isPresent() && TrafficSpikeRule.isSpike(history.getOrDefault(day, 0L), expected.get());
        }).toList();
    }

    @Nested
    class Flags {

        @Test
        void aBurstOnOneDay() {
            // GIVEN
            final Map<LocalDate, Long> history = history(day -> day.equals(DAY.minusDays(3)) ? 1500L : 300L);

            // WHEN
            final List<LocalDate> flagged = flagged(history);

            // THEN
            assertThat(flagged).as("the flagged days").containsExactly(DAY.minusDays(3));
            assertThat(TrafficSpikeRule.expected(DAY.minusDays(3), history)).as("the expected events").contains(300L);
        }

        @Test
        void aSecondBurstAsWellAsTheFirst() {
            // GIVEN two bursts a few days apart: medians are not raised by the first
            final Map<LocalDate, Long> history = history(
                    day -> day.equals(DAY.minusDays(10)) || day.equals(DAY.minusDays(4)) ? 2000L : 300L);

            // WHEN
            final List<LocalDate> flagged = flagged(history);

            // THEN
            assertThat(flagged).as("the flagged days").containsExactly(DAY.minusDays(10), DAY.minusDays(4));
        }

        @Test
        void exactlyThreeTimesTheExpectedEvents() {
            assertThat(TrafficSpikeRule.isSpike(900, 300)).as("three times as many").isTrue();
            assertThat(TrafficSpikeRule.isSpike(899, 300)).as("just under three times").isFalse();
        }

        @Test
        void exactlyOneHundredMoreThanExpected() {
            assertThat(TrafficSpikeRule.isSpike(150, 50)).as("100 more").isTrue();
            assertThat(TrafficSpikeRule.isSpike(149, 50)).as("99 more").isFalse();
        }

        @Test
        void aDayWithTrafficAfterDaysWithoutAny() {
            // GIVEN a site whose traffic stopped for days, then came back as a burst
            final Map<LocalDate, Long> history = history(day -> {
                if (day.equals(DAY)) {
                    return 3000L;
                }
                return day.isAfter(DAY.minusDays(10)) ? 0L : 400L;
            });

            // WHEN
            final List<LocalDate> flagged = flagged(history);

            // THEN days without events do not lower the expected events
            assertThat(flagged).as("the flagged days").containsExactly(DAY);
        }
    }

    @Nested
    class DoesNotFlag {

        @Test
        void steadyGrowth() {
            // GIVEN traffic that grows by 4% a day, ten times over in 60 days
            final Map<LocalDate, Long> history = history(
                    day -> Math.round(100 * Math.pow(1.04, 60 - DAY.toEpochDay() + day.toEpochDay())));

            // WHEN
            final List<LocalDate> flagged = flagged(history);

            // THEN
            assertThat(flagged).as("the flagged days").isEmpty();
        }

        @Test
        void aBusyDayOfTheWeek() {
            // GIVEN a site that gets six times its usual traffic every Saturday
            final Map<LocalDate, Long> history = history(
                    day -> day.getDayOfWeek() == DayOfWeek.SATURDAY ? 1800L : 300L);

            // WHEN
            final List<LocalDate> flagged = flagged(history);

            // THEN
            assertThat(flagged).as("the flagged days").isEmpty();
            assertThat(TrafficSpikeRule.expected(LocalDate.of(2026, 12, 19), history))
                    .as("the expected events of a Saturday").contains(1800L);
        }

        @Test
        void aQuietWeekend() {
            // GIVEN a site that gets most of its traffic on weekdays
            final Map<LocalDate, Long> history = history(day -> switch (day.getDayOfWeek()) {
                case SATURDAY, SUNDAY -> 60L;
                default -> 900L;
            });

            // WHEN
            final List<LocalDate> flagged = flagged(history);

            // THEN
            assertThat(flagged).as("the flagged days").isEmpty();
        }

        @Test
        void aSmallSiteWithAFewMoreVisits() {
            // GIVEN ten times the usual traffic, but only 90 events more
            final Map<LocalDate, Long> history = history(day -> day.equals(DAY) ? 100L : 10L);

            // WHEN
            final List<LocalDate> flagged = flagged(history);

            // THEN
            assertThat(flagged).as("the flagged days").isEmpty();
        }

        @Test
        void aNewSite() {
            // GIVEN a site with events on only the 6 days before a burst
            final Map<LocalDate, Long> history = new HashMap<>();
            for (int back = 1; back <= 6; back++) {
                history.put(DAY.minusDays(back), 200L);
            }
            history.put(DAY, 5000L);

            // WHEN
            final Optional<Long> expected = TrafficSpikeRule.expected(DAY, history);

            // THEN
            assertThat(expected).as("the expected events of a day after 6 days with events").isEmpty();
            history.put(DAY.minusDays(7), 200L);
            assertThat(TrafficSpikeRule.expected(DAY, history)).as("after 7 days with events").contains(200L);
        }
    }

    @Nested
    class Expects {

        @Test
        void theMedianOfTheDaysBefore() {
            // GIVEN 200 events on each of the last 14 days and 101 on each of the 14 days before
            final Map<LocalDate, Long> history = new HashMap<>();
            for (int back = 1; back <= 28; back++) {
                history.put(DAY.minusDays(back), back <= 14 ? 200L : 101L);
            }
            history.put(DAY.minusDays(29), 100_000L);

            // WHEN
            final Optional<Long> expected = TrafficSpikeRule.expected(DAY, history);

            // THEN the middle of 28 values, 101 and 200, rounded half up (the Wednesdays give the same); the 29th
            // day back is not counted
            assertThat(expected).as("the expected events").contains(151L);
        }

        @Test
        void theWeekdayMedianWhenItIsHigher() {
            // GIVEN 200 events a day, and 700, 800, 900 and 1000 on the four Wednesdays before
            final Map<LocalDate, Long> history = history(day -> 200L);
            for (int weeks = 1; weeks <= 4; weeks++) {
                history.put(DAY.minusWeeks(weeks), 600L + 100 * weeks);
            }
            history.put(DAY.minusWeeks(5), 100_000L);

            // WHEN
            final Optional<Long> expected = TrafficSpikeRule.expected(DAY, history);

            // THEN the median of the four Wednesdays; the fifth week back is not counted
            assertThat(expected).as("the expected events").contains(850L);
        }

        @Test
        void atLeastOneEvent() {
            assertThat(TrafficSpikeRule.isSpike(0, 1)).as("no events on a day").isFalse();
        }
    }
}
