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
 * starts before the retention period, so data that has expired but is not yet dropped stays hidden
 * (docs/ARCHITECTURE.md section 9.1), and never ends after today.
 *
 * @param preset how it was chosen
 * @param from the first local date
 * @param to the last local date
 * @param timezone the site's timezone
 */
record StatsRange(Preset preset, LocalDate from, LocalDate to, ZoneId timezone) {

    /** How long data is kept in Phase 1, for every site. */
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
     * Resolves the range query parameters on today's date in the site's timezone.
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
        final Preset preset = range == null ? Preset.LAST_30_DAYS : Arrays.stream(Preset.values())
                .filter(value -> value.apiName.equals(range)).findFirst()
                .orElseThrow(() -> invalid("range", FieldError.INVALID_FORMAT, "range is one of today, yesterday, 7d, "
                        + "30d, 90d, month, last_month and custom."));
        final LocalDate today = LocalDate.now(clock.withZone(timezone));
        if (preset != Preset.CUSTOM) {
            if (from != null || to != null) {
                throw invalid(from != null ? "from" : "to", "out_of_range",
                        "from and to are allowed only with range=custom.");
            }
            return switch (preset) {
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
        }
        final LocalDate first = date("from", from);
        final LocalDate last = date("to", to);
        final LocalDate earliest = today.minus(RETENTION);
        if (first.isBefore(earliest)) {
            throw invalid("from", "out_of_range", "from cannot be before " + earliest
                    + ": data is kept for 24 months.");
        }
        if (last.isAfter(today)) {
            throw invalid("to", "out_of_range", "to cannot be after today (" + today + ").");
        }
        if (first.isAfter(last)) {
            throw invalid("from", "out_of_range", "from cannot be after to.");
        }
        return new StatsRange(preset, first, last, timezone);
    }

    private static LocalDate date(final String name, final @Nullable String value) {
        if (value == null) {
            throw invalid(name, "required", name + " is required with range=custom.");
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
