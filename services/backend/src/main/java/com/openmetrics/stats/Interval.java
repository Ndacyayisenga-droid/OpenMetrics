package com.openmetrics.stats;

import com.openmetrics.FieldError;
import com.openmetrics.ValidationFailedException;
import org.jspecify.annotations.Nullable;

/**
 * The length of a point of {@code stats/timeseries}, with the ClickHouse expressions of a point's start as epoch
 * seconds: over events, and over sessions by their start. Each has one parameter, the site's timezone.
 */
enum Interval {

    /** One local date: starts at its midnight in the site's timezone. */
    DAY("toUnixTimestamp(toDateTime(local_date, ?))", "toUnixTimestamp(toDateTime(start_date, ?))"),

    /**
     * One hour of the site's local time. On a daylight-saving change the repeated hour is two points with different
     * starts.
     */
    HOUR("toUnixTimestamp(toStartOfHour(timestamp, ?))", "toUnixTimestamp(toStartOfHour(started_at, ?))");

    /** The longest range, in local dates, shown per hour. */
    static final int MAX_HOURLY_DAYS = 7;

    private final String start;

    private final String sessionStart;

    Interval(final String start, final String sessionStart) {
        this.start = start;
        this.sessionStart = sessionStart;
    }

    /** The start of the point an event is in. */
    String start() {
        return start;
    }

    /** The start of the point a session is in: the point of its first event. */
    String sessionStart() {
        return sessionStart;
    }

    /**
     * Reads the {@code interval} query parameter.
     *
     * @param name {@code day}, {@code hour}, or {@code null} for {@code day}
     * @return the interval
     * @throws ValidationFailedException if the name is unknown
     */
    static Interval parse(final @Nullable String name) {
        if (name == null || "day".equals(name)) {
            return DAY;
        }
        if ("hour".equals(name)) {
            return HOUR;
        }
        throw new ValidationFailedException(
                new FieldError("#/query/interval", FieldError.INVALID_FORMAT, "interval is day or hour."));
    }
}
