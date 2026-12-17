package com.openmetrics.stats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.openmetrics.FieldError;
import com.openmetrics.ValidationFailedException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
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
}
