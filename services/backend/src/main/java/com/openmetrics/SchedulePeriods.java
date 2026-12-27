package com.openmetrics;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;

/**
 * The periods of schedules (scheduled exports and email reports), in the site's timezone: a day, a week from Monday
 * to Sunday, or a calendar month. A run covers the period that ended before its day, and runs at {@link #RUN_TIME}
 * local time, when the nightly rollups (sessions) of the period's last day are built.
 */
public final class SchedulePeriods {

    /** The local time of day a schedule runs. */
    public static final LocalTime RUN_TIME = LocalTime.of(6, 0);

    private SchedulePeriods() {
    }

    /**
     * A range of local dates, both included.
     *
     * @param from the first date
     * @param to the last date
     */
    public record Period(LocalDate from, LocalDate to) {
    }

    /** The period of a frequency that contains a date. */
    public static Period containing(final String frequency, final LocalDate date) {
        return switch (frequency) {
            case "daily" -> new Period(date, date);
            case "weekly" -> {
                final LocalDate monday = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
                yield new Period(monday, monday.plusDays(6));
            }
            case "monthly" -> new Period(date.withDayOfMonth(1), date.with(TemporalAdjusters.lastDayOfMonth()));
            default -> throw new IllegalArgumentException("Unknown frequency: " + frequency);
        };
    }

    /**
     * The period a run on a local date exports: the last one that ended before that date. A run that is late, after
     * an outage, still exports a whole period.
     */
    public static Period exportedOn(final String frequency, final LocalDate runDate) {
        return containing(frequency, containing(frequency, runDate).from().minusDays(1));
    }

    /**
     * The next run after a moment: {@link #RUN_TIME} on the day after the current period ends.
     *
     * @param frequency {@code daily}, {@code weekly} or {@code monthly}
     * @param zone the site's timezone
     * @param now the moment
     * @return the next run
     */
    public static Instant nextRun(final String frequency, final ZoneId zone, final Instant now) {
        final LocalDate today = LocalDate.ofInstant(now, zone);
        return containing(frequency, today).to().plusDays(1).atTime(RUN_TIME).atZone(zone).toInstant();
    }
}
