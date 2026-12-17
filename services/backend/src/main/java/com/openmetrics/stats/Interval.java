package com.openmetrics.stats;

import com.openmetrics.FieldError;
import com.openmetrics.ValidationFailedException;
import org.jspecify.annotations.Nullable;

/**
 * The length of a point of {@code stats/timeseries}, with the ClickHouse expression of a point's start as epoch
 * seconds; its one parameter is the site's timezone.
 */
enum Interval {

    /** One local date: starts at its midnight in the site's timezone. */
    DAY("toUnixTimestamp(toDateTime(local_date, ?))"),

    /**
     * One hour of the site's local time. On a daylight-saving change the repeated hour is two points with different
     * starts.
     */
    HOUR("toUnixTimestamp(toStartOfHour(timestamp, ?))");

    /** The longest range, in local dates, shown per hour. */
    static final int MAX_HOURLY_DAYS = 7;

    private final String start;

    Interval(final String start) {
        this.start = start;
    }

    String start() {
        return start;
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
