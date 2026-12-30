package com.openmetrics.stats;

import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.LoadingCache;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * The local dates a rollup holds ({@code events_daily}, the start dates of {@code sessions} and of
 * {@code pages_daily}, or a dimension of
 * {@code breakdowns_daily}), from the PostgreSQL table {@code rollup_progress}: stats queries read these days from
 * the rollup and every other day from the raw events. The methods without a rollup name are those of
 * {@code events_daily}.
 */
@Component
class RollupWindow {

    static final String EVENTS_DAILY = "events_daily";

    static final String SESSIONS = "sessions";

    /** The start dates built into {@code pages_daily}. */
    static final String PAGES = "pages";

    /** The prefix of the rollups of {@code breakdowns_daily}, one per dimension ({@link Dimension#rollup()}). */
    static final String BREAKDOWNS_DAILY = "breakdowns_daily";

    /**
     * The first and the last built local date; every date between them is built.
     *
     * @param from the first date
     * @param through the last date
     */
    record Days(LocalDate from, LocalDate through) {

        Days {
            Objects.requireNonNull(from, "from must not be null");
            Objects.requireNonNull(through, "through must not be null");
        }

        /** Whether the day is one of the built days. */
        boolean contains(final LocalDate day) {
            return !day.isBefore(from) && !day.isAfter(through);
        }
    }

    private final JdbcTemplate jdbc;

    private final LoadingCache<String, Optional<Days>> cached;

    RollupWindow(final JdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
        this.cached = Caffeine.newBuilder().expireAfterWrite(Duration.ofMinutes(1))
                .build(rollup -> Optional.ofNullable(read(rollup)));
    }

    /**
     * The built days, as known at most a minute ago. The range only grows, so an older answer only makes queries
     * read a day from the raw events that the rollup already holds.
     *
     * @return the days, or {@code null} if none is built
     */
    @Nullable Days current() {
        return current(EVENTS_DAILY);
    }

    /**
     * The built days of a rollup, as known at most a minute ago (see {@link #current()}).
     *
     * @param rollup the rollup's name
     * @return the days, or {@code null} if none is built
     */
    @Nullable Days current(final String rollup) {
        return cached.get(rollup).orElse(null);
    }

    /** The built days, as stored now; {@code null} if none is built. */
    @Nullable Days read() {
        return read(EVENTS_DAILY);
    }

    /** The built days of a rollup, as stored now; {@code null} if none is built. */
    @Nullable Days read(final String rollup) {
        final List<Days> days = jdbc.query(
                "SELECT built_from, built_through FROM rollup_progress WHERE rollup = ?",
                (row, number) -> new Days(row.getObject(1, LocalDate.class), row.getObject(2, LocalDate.class)),
                rollup);
        return days.isEmpty() ? null : days.getFirst();
    }

    /**
     * Records that a day is built. Days must be built in order, starting at most one day after the last built day,
     * so the range stays without gaps.
     *
     * @param day the built day
     */
    void built(final LocalDate day) {
        built(EVENTS_DAILY, day);
    }

    /**
     * Records that a day of a rollup is built, under the rules of {@link #built(LocalDate)}.
     *
     * @param rollup the rollup's name
     * @param day the built day
     */
    void built(final String rollup, final LocalDate day) {
        jdbc.update("""
                INSERT INTO rollup_progress (rollup, built_from, built_through) VALUES (?, ?, ?)
                ON CONFLICT (rollup) DO UPDATE SET built_from = LEAST(rollup_progress.built_from, EXCLUDED.built_from),
                    built_through = GREATEST(rollup_progress.built_through, EXCLUDED.built_through), updated_at = now()
                """, rollup, day, day);
    }
}
