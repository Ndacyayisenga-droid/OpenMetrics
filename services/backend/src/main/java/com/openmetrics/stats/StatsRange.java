package com.openmetrics.stats;

import com.openmetrics.FieldError;
import com.openmetrics.ValidationFailedException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.Period;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * A range of local dates in the site's timezone, both ends included (contracts/openapi.yaml, Stats tag). It never
 * starts before the site's retention period, so data that has expired but is not yet deleted stays hidden
 * (docs/ARCHITECTURE.md section 9.1): a preset range is cut to it, and a custom one that starts earlier is refused.
 * It never ends after today.
 *
 * @param preset how it was chosen
 * @param from the first local date
 * @param to the last local date
 * @param timezone the site's timezone
 */
record StatsRange(Preset preset, LocalDate from, LocalDate to, ZoneId timezone) {

    /** How long data is kept by default, and at most (the ClickHouse TTLs). */
    static final Period RETENTION = Period.ofMonths(24);

    /** The values of the {@code range} query parameter. */
    enum Preset {
        TODAY("today"), YESTERDAY("yesterday"), LAST_7_DAYS("7d"), LAST_30_DAYS("30d"), LAST_90_DAYS("90d"),
        MONTH("month"), LAST_MONTH("last_month"), CUSTOM("custom");

        private final String apiName;

        Preset(final String apiName) {
            this.apiName = apiName;
        }

        String apiName() {
            return apiName;
        }
    }

    StatsRange {
        Objects.requireNonNull(preset, "preset must not be null");
        Objects.requireNonNull(from, "from must not be null");
        Objects.requireNonNull(to, "to must not be null");
        Objects.requireNonNull(timezone, "timezone must not be null");
        if (from.isAfter(to)) {
            throw new IllegalArgumentException("from must not be after to");
        }
    }

    /** The number of local dates. */
    int days() {
        return Math.toIntExact(ChronoUnit.DAYS.between(from, to) + 1);
    }

    /**
     * Resolves the range query parameters on today's date in the site's timezone, with the default retention period.
     *
     * @param range the {@code range} parameter, or {@code null} for {@code 30d}
     * @param from the {@code from} parameter: only with {@code custom}, then required
     * @param to the {@code to} parameter: only with {@code custom}, then required
     * @param timezone the site's timezone
     * @param clock the current time
     * @return the range
     * @throws ValidationFailedException if a parameter is unknown, missing, not allowed or out of range
     */
    static StatsRange resolve(final @Nullable String range, final @Nullable String from, final @Nullable String to,
            final ZoneId timezone, final Clock clock) {
        return resolve(range, from, to, timezone, RETENTION, clock);
    }

    /**
     * Resolves the range query parameters on today's date in the site's timezone.
     *
     * @param range the {@code range} parameter, or {@code null} for {@code 30d}
     * @param from the {@code from} parameter: only with {@code custom}, then required
     * @param to the {@code to} parameter: only with {@code custom}, then required
     * @param timezone the site's timezone
     * @param retention the site's retention period: a preset range is cut to it, a custom range must lie in it
     * @param clock the current time
     * @return the range
     * @throws ValidationFailedException if a parameter is unknown, missing, not allowed or out of range
     */
    static StatsRange resolve(final @Nullable String range, final @Nullable String from, final @Nullable String to,
            final ZoneId timezone, final Period retention, final Clock clock) {
        final Preset preset = range == null ? Preset.LAST_30_DAYS : Arrays.stream(Preset.values())
                .filter(value -> value.apiName.equals(range)).findFirst()
                .orElseThrow(() -> invalid("range", FieldError.INVALID_FORMAT, "range is one of today, yesterday, 7d, "
                        + "30d, 90d, month, last_month and custom."));
        final LocalDate today = LocalDate.now(clock.withZone(timezone));
        final LocalDate earliest = today.minus(retention);
        if (preset != Preset.CUSTOM) {
            if (from != null || to != null) {
                throw invalid(from != null ? "from" : "to", "out_of_range",
                        "from and to are allowed only with range=custom.");
            }
            final StatsRange resolved = switch (preset) {
                case TODAY -> new StatsRange(preset, today, today, timezone);
                case YESTERDAY -> new StatsRange(preset, today.minusDays(1), today.minusDays(1), timezone);
                case LAST_7_DAYS -> new StatsRange(preset, today.minusDays(6), today, timezone);
                case LAST_30_DAYS -> new StatsRange(preset, today.minusDays(29), today, timezone);
                case LAST_90_DAYS -> new StatsRange(preset, today.minusDays(89), today, timezone);
                case MONTH -> new StatsRange(preset, today.withDayOfMonth(1), today, timezone);
                case LAST_MONTH -> new StatsRange(preset, today.minusMonths(1).withDayOfMonth(1),
                        today.withDayOfMonth(1).minusDays(1), timezone);
                case CUSTOM -> throw new IllegalStateException();
            };
            return resolved.from.isBefore(earliest)
                    ? new StatsRange(preset, earliest, resolved.to, timezone)
                    : resolved;
        }
        final LocalDate first = date("from", from);
        final LocalDate last = date("to", to);
        if (first.isBefore(earliest)) {
            throw invalid("from", "out_of_range", "from cannot be before " + earliest
                    + ": data is kept for " + months(retention) + ".");
        }
        if (last.isAfter(today)) {
            throw invalid("to", "out_of_range", "to cannot be after today (" + today + ").");
        }
        if (first.isAfter(last)) {
            throw invalid("from", "out_of_range", "from cannot be after to.");
        }
        return new StatsRange(preset, first, last, timezone);
    }

    /**
     * Resolves the comparison query parameters against this range (contracts/openapi.yaml, Stats tag,
     * "Comparisons").
     *
     * @param compare the {@code compare} parameter, or {@code null} for no comparison
     * @param compareFrom the {@code compare_from} parameter: only with {@code custom}, then required
     * @param compareTo the {@code compare_to} parameter: only with {@code custom}, then required
     * @param clock the current time
     * @return the comparison range, a {@code custom} range of whole dates, or {@code null} without {@code compare}
     * @throws ValidationFailedException if a parameter is unknown, missing, not allowed or out of range, or the
     *         comparison ends before the retention period
     */
    @Nullable StatsRange comparison(final @Nullable String compare, final @Nullable String compareFrom,
            final @Nullable String compareTo, final Clock clock) {
        return comparison(compare, compareFrom, compareTo, RETENTION, clock);
    }

    /**
     * Resolves the comparison query parameters against this range within a retention period.
     *
     * @param compare the {@code compare} parameter, or {@code null} for no comparison
     * @param compareFrom the {@code compare_from} parameter: only with {@code custom}, then required
     * @param compareTo the {@code compare_to} parameter: only with {@code custom}, then required
     * @param retention the site's retention period
     * @param clock the current time
     * @return the comparison range, or {@code null} without {@code compare}
     * @throws ValidationFailedException if a parameter is invalid, or the comparison ends before the retention period
     */
    @Nullable StatsRange comparison(final @Nullable String compare, final @Nullable String compareFrom,
            final @Nullable String compareTo, final Period retention, final Clock clock) {
        if (compare == null) {
            if (compareFrom != null || compareTo != null) {
                throw invalid(compareFrom != null ? "compare_from" : "compare_to", "out_of_range",
                        "compare_from and compare_to are allowed only with compare=custom.");
            }
            return null;
        }
        final Comparison comparison = Arrays.stream(Comparison.values())
                .filter(value -> value.apiName.equals(compare)).findFirst()
                .orElseThrow(() -> invalid("compare", FieldError.INVALID_FORMAT,
                        "compare is one of previous_period, previous_year and custom."));
        final LocalDate today = LocalDate.now(clock.withZone(timezone));
        final LocalDate earliest = today.minus(retention);
        if (comparison == Comparison.CUSTOM) {
            final LocalDate first = date("compare_from", compareFrom, "compare=custom");
            final LocalDate last = date("compare_to", compareTo, "compare=custom");
            if (first.isBefore(earliest)) {
                throw invalid("compare_from", "out_of_range", "compare_from cannot be before " + earliest
                        + ": data is kept for " + months(retention) + ".");
            }
            if (last.isAfter(today)) {
                throw invalid("compare_to", "out_of_range", "compare_to cannot be after today (" + today + ").");
            }
            if (first.isAfter(last)) {
                throw invalid("compare_from", "out_of_range", "compare_from cannot be after compare_to.");
            }
            return new StatsRange(Preset.CUSTOM, first, last, timezone);
        }
        if (compareFrom != null || compareTo != null) {
            throw invalid(compareFrom != null ? "compare_from" : "compare_to", "out_of_range",
                    "compare_from and compare_to are allowed only with compare=custom.");
        }
        final LocalDate first = comparison == Comparison.PREVIOUS_PERIOD ? from.minusDays(days()) : from.minusYears(1);
        final LocalDate last = comparison == Comparison.PREVIOUS_PERIOD ? from.minusDays(1) : to.minusYears(1);
        if (last.isBefore(earliest)) {
            throw invalid("compare", "out_of_range", "The comparison ends before " + earliest
                    + ": data is kept for " + months(retention) + ".");
        }
        return new StatsRange(Preset.CUSTOM, first.isBefore(earliest) ? earliest : first, last, timezone);
    }

    private static String months(final Period retention) {
        final long months = retention.toTotalMonths();
        return months == 1 ? "1 month" : months + " months";
    }

    /** The values of the {@code compare} query parameter. */
    private enum Comparison {
        PREVIOUS_PERIOD("previous_period"), PREVIOUS_YEAR("previous_year"), CUSTOM("custom");

        private final String apiName;

        Comparison(final String apiName) {
            this.apiName = apiName;
        }
    }

    private static LocalDate date(final String name, final @Nullable String value) {
        return date(name, value, "range=custom");
    }

    private static LocalDate date(final String name, final @Nullable String value, final String requiredWith) {
        if (value == null) {
            throw invalid(name, "required", name + " is required with " + requiredWith + ".");
        }
        try {
            return LocalDate.parse(value);
        } catch (final DateTimeParseException exception) {
            throw invalid(name, FieldError.INVALID_FORMAT, name + " is a date such as 2026-12-31.");
        }
    }

    private static ValidationFailedException invalid(final String name, final String code, final String detail) {
        return new ValidationFailedException(new FieldError("#/query/" + name, code, detail));
    }
}
