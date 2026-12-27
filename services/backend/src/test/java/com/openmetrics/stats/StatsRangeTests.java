package com.openmetrics.stats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.openmetrics.FieldError;
import com.openmetrics.ValidationFailedException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class StatsRangeTests {

    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

    /** 2026-12-17 in Berlin, while it is still 2026-12-16 in UTC. */
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-16T23:30:00Z"), ZoneOffset.UTC);

    private static StatsRange resolve(final String range, final String from, final String to) {
        return StatsRange.resolve(range, from, to, BERLIN, CLOCK);
    }

    @ParameterizedTest
    @CsvSource(nullValues = "null", value = {
        "null,       2026-11-18, 2026-12-17, 30",
        "today,      2026-12-17, 2026-12-17, 1",
        "yesterday,  2026-12-16, 2026-12-16, 1",
        "7d,         2026-12-11, 2026-12-17, 7",
        "30d,        2026-11-18, 2026-12-17, 30",
        "90d,        2026-09-19, 2026-12-17, 90",
        "month,      2026-12-01, 2026-12-17, 17",
        "last_month, 2026-11-01, 2026-11-30, 30"})
    void shouldResolveEachPresetOnTheSitesLocalDate(final String preset, final LocalDate from, final LocalDate to,
            final int days) {
        // WHEN
        final StatsRange range = resolve(preset, null, null);

        // THEN
        assertThat(range.from()).isEqualTo(from);
        assertThat(range.to()).isEqualTo(to);
        assertThat(range.days()).isEqualTo(days);
        assertThat(range.timezone()).isEqualTo(BERLIN);
    }

    @Test
    void shouldResolveACustomRangeFromTheStartOfRetentionToToday() {
        // WHEN
        final StatsRange range = resolve("custom", "2024-12-17", "2026-12-17");

        // THEN
        assertThat(range.preset()).isEqualTo(StatsRange.Preset.CUSTOM);
        assertThat(range.days()).isEqualTo(731);
    }

    @ParameterizedTest
    @CsvSource(nullValues = "null", value = {
        "week,   null,       null,       #/query/range, invalid_format",
        "7d,     2026-12-01, null,       #/query/from,  out_of_range",
        "7d,     null,       2026-12-01, #/query/to,    out_of_range",
        "custom, null,       2026-12-01, #/query/from,  required",
        "custom, 2026-12-01, null,       #/query/to,    required",
        "custom, 01.12.2026, 2026-12-02, #/query/from,  invalid_format",
        "custom, 2024-12-16, 2026-12-01, #/query/from,  out_of_range",
        "custom, 2026-12-01, 2026-12-18, #/query/to,    out_of_range",
        "custom, 2026-12-02, 2026-12-01, #/query/from,  out_of_range"})
    void shouldRefuseAnInvalidRange(final String range, final String from, final String to, final String pointer,
            final String code) {
        assertThatThrownBy(() -> resolve(range, from, to))
                .isInstanceOfSatisfying(ValidationFailedException.class, exception -> assertThat(exception.errors())
                        .extracting(FieldError::pointer, FieldError::code)
                        .containsExactly(tuple(pointer, code)));
    }

    @ParameterizedTest
    @CsvSource(nullValues = "null", value = {
        "today,      null,       null,       previous_period, 2026-12-16, 2026-12-16",
        "7d,         null,       null,       previous_period, 2026-12-04, 2026-12-10",
        "month,      null,       null,       previous_period, 2026-11-14, 2026-11-30",
        "last_month, null,       null,       previous_period, 2026-10-02, 2026-10-31",
        "7d,         null,       null,       previous_year,   2025-12-11, 2025-12-17",
        "custom,     2026-02-01, 2026-02-28, previous_period, 2026-01-04, 2026-01-31"})
    void shouldResolveTheComparisonOfARange(final String preset, final String from, final String to,
            final String compare, final LocalDate expectedFrom, final LocalDate expectedTo) {
        // GIVEN
        final StatsRange range = resolve(preset, from, to);

        // WHEN
        final StatsRange comparison = range.comparison(compare, null, null, CLOCK);

        // THEN
        assertThat(comparison).isNotNull();
        assertThat(comparison.from()).as("from").isEqualTo(expectedFrom);
        assertThat(comparison.to()).as("to").isEqualTo(expectedTo);
        assertThat(comparison.preset()).as("preset").isEqualTo(StatsRange.Preset.CUSTOM);
        assertThat(comparison.timezone()).as("timezone").isEqualTo(BERLIN);
    }

    @Test
    void shouldCompareLeapDayWithTheTwentyEighthOfFebruaryOfThePreviousYear() {
        // GIVEN: 2025-02-28 to 2025-03-01 is within retention of a later clock
        final Clock later = Clock.fixed(Instant.parse("2026-02-01T12:00:00Z"), ZoneOffset.UTC);
        final StatsRange range = StatsRange.resolve("custom", "2025-02-28", "2025-03-01", BERLIN, later);
        final StatsRange leap = new StatsRange(StatsRange.Preset.CUSTOM, LocalDate.parse("2028-02-29"),
                LocalDate.parse("2028-02-29"), BERLIN);

        // WHEN
        final StatsRange comparison = range.comparison("previous_year", null, null, later);
        final StatsRange leapComparison = leap.comparison("previous_year", null, null,
                Clock.fixed(Instant.parse("2028-03-01T12:00:00Z"), ZoneOffset.UTC));

        // THEN
        assertThat(comparison.from()).isEqualTo(LocalDate.parse("2024-02-28"));
        assertThat(comparison.to()).isEqualTo(LocalDate.parse("2024-03-01"));
        assertThat(comparison.days()).as("days, with the leap day").isEqualTo(3);
        assertThat(leapComparison.from()).isEqualTo(LocalDate.parse("2027-02-28"));
        assertThat(leapComparison.to()).isEqualTo(LocalDate.parse("2027-02-28"));
    }

    @Test
    void shouldCutAComparisonThatStartsBeforeRetention() {
        // GIVEN: from the first date of retention; the previous period would start 10 days earlier
        final StatsRange range = resolve("custom", "2024-12-17", "2024-12-26");

        // WHEN / THEN: it ends before retention, so it is refused
        assertThatThrownBy(() -> range.comparison("previous_period", null, null, CLOCK))
                .isInstanceOfSatisfying(ValidationFailedException.class, exception -> assertThat(exception.errors())
                        .extracting(FieldError::pointer, FieldError::code)
                        .containsExactly(tuple("#/query/compare", "out_of_range")));

        // GIVEN: a range whose previous period starts before retention and ends after its start
        final StatsRange later = resolve("custom", "2024-12-22", "2025-01-10");

        // WHEN
        final StatsRange comparison = later.comparison("previous_period", null, null, CLOCK);

        // THEN: 2024-12-02 to 2024-12-21, cut to 2024-12-17 to 2024-12-21
        assertThat(comparison.from()).as("from, cut to retention").isEqualTo(LocalDate.parse("2024-12-17"));
        assertThat(comparison.to()).as("to").isEqualTo(LocalDate.parse("2024-12-21"));
    }

    @Test
    void shouldResolveACustomComparisonAndNoneWithoutCompare() {
        // GIVEN
        final StatsRange range = resolve("7d", null, null);

        // WHEN
        final StatsRange comparison = range.comparison("custom", "2026-01-01", "2026-01-31", CLOCK);

        // THEN
        assertThat(comparison.from()).isEqualTo(LocalDate.parse("2026-01-01"));
        assertThat(comparison.to()).isEqualTo(LocalDate.parse("2026-01-31"));
        assertThat(range.comparison(null, null, null, CLOCK)).as("without compare").isNull();
    }

    @ParameterizedTest
    @CsvSource(nullValues = "null", value = {
        "week,            null,       null,       #/query/compare,      invalid_format",
        "null,            2026-12-01, null,       #/query/compare_from, out_of_range",
        "null,            null,       2026-12-01, #/query/compare_to,   out_of_range",
        "previous_period, 2026-12-01, null,       #/query/compare_from, out_of_range",
        "previous_year,   null,       2026-12-01, #/query/compare_to,   out_of_range",
        "custom,          null,       2026-12-01, #/query/compare_from, required",
        "custom,          2026-12-01, null,       #/query/compare_to,   required",
        "custom,          01.12.2026, 2026-12-02, #/query/compare_from, invalid_format",
        "custom,          2024-12-16, 2026-12-01, #/query/compare_from, out_of_range",
        "custom,          2026-12-01, 2026-12-18, #/query/compare_to,   out_of_range",
        "custom,          2026-12-02, 2026-12-01, #/query/compare_from, out_of_range"})
    void shouldRefuseAnInvalidComparison(final String compare, final String from, final String to,
            final String pointer, final String code) {
        // GIVEN
        final StatsRange range = resolve("7d", null, null);

        // WHEN / THEN
        assertThatThrownBy(() -> range.comparison(compare, from, to, CLOCK))
                .isInstanceOfSatisfying(ValidationFailedException.class, exception -> assertThat(exception.errors())
                        .extracting(FieldError::pointer, FieldError::code)
                        .containsExactly(tuple(pointer, code)));
    }

    @Nested
    class SiteRetention {

        private static final Period ONE_MONTH = Period.ofMonths(1);

        @Test
        void shouldCutAPresetRangeToTheSitesRetention() {
            // GIVEN today in Berlin is 2026-12-17; one month of retention keeps 2026-11-17 onwards

            // WHEN
            final StatsRange range = StatsRange.resolve("90d", null, null, BERLIN, ONE_MONTH, CLOCK);

            // THEN
            assertThat(range.from()).as("from, cut").isEqualTo(LocalDate.parse("2026-11-17"));
            assertThat(range.to()).as("to").isEqualTo(LocalDate.parse("2026-12-17"));
            assertThat(range.preset()).isEqualTo(StatsRange.Preset.LAST_90_DAYS);
        }

        @Test
        void shouldKeepAPresetRangeInsideTheRetention() {
            final StatsRange range = StatsRange.resolve("7d", null, null, BERLIN, ONE_MONTH, CLOCK);

            assertThat(range.from()).isEqualTo(LocalDate.parse("2026-12-11"));
        }

        @Test
        void shouldRefuseACustomRangeBeforeTheSitesRetention() {
            assertThatThrownBy(() -> StatsRange.resolve("custom", "2026-11-16", "2026-12-01", BERLIN, ONE_MONTH, CLOCK))
                    .isInstanceOfSatisfying(ValidationFailedException.class, exception -> assertThat(exception.errors())
                            .extracting(FieldError::pointer, FieldError::code, FieldError::detail)
                            .containsExactly(tuple("#/query/from", "out_of_range",
                                    "from cannot be before 2026-11-17: data is kept for 1 month.")));
            assertThat(StatsRange.resolve("custom", "2026-11-17", "2026-12-01", BERLIN, ONE_MONTH, CLOCK).from())
                    .as("the first kept date").isEqualTo(LocalDate.parse("2026-11-17"));
        }

        @Test
        void shouldCutOrRefuseAComparisonBeforeTheSitesRetention() {
            // GIVEN
            final StatsRange range = StatsRange.resolve("7d", null, null, BERLIN, ONE_MONTH, CLOCK);
            final StatsRange month = StatsRange.resolve("custom", "2026-11-20", "2026-12-17", BERLIN, ONE_MONTH, CLOCK);

            // WHEN / THEN
            assertThat(range.comparison("previous_period", null, null, ONE_MONTH, CLOCK).from())
                    .as("previous 7 days, inside").isEqualTo(LocalDate.parse("2026-12-04"));
            assertThat(month.comparison("previous_period", null, null, ONE_MONTH, CLOCK).from())
                    .as("cut to retention").isEqualTo(LocalDate.parse("2026-11-17"));
            assertThatThrownBy(() -> range.comparison("previous_year", null, null, ONE_MONTH, CLOCK))
                    .isInstanceOfSatisfying(ValidationFailedException.class, exception -> assertThat(exception.errors())
                            .extracting(FieldError::pointer, FieldError::detail)
                            .containsExactly(tuple("#/query/compare",
                                    "The comparison ends before 2026-11-17: data is kept for 1 month.")));
            assertThat(range.comparison("custom", "2026-11-01", "2026-11-30", Period.ofMonths(3), CLOCK).from())
                    .as("three months keep November").isEqualTo(LocalDate.parse("2026-11-01"));
        }
    }
}
