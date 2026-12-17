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
 * The local dates {@code events_daily} holds, from the PostgreSQL table {@code rollup_progress}: stats queries read
 * these days from the rollup and every other day from the raw events.
 */
@Component
class RollupWindow {

    static final String EVENTS_DAILY = "events_daily";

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
    }

    private final JdbcTemplate jdbc;

    private final LoadingCache<String, Optional<Days>> cached;

    RollupWindow(final JdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
        this.cached = Caffeine.newBuilder().expireAfterWrite(Duration.ofMinutes(1))
                .build(rollup -> Optional.ofNullable(read()));
    }

    /**
     * The built days, as known at most a minute ago. The range only grows, so an older answer only makes queries
     * read a day from the raw events that the rollup already holds.
     *
     * @return the days, or {@code null} if none is built
     */
    @Nullable Days current() {
        return cached.get(EVENTS_DAILY).orElse(null);
    }

    /** The built days, as stored now; {@code null} if none is built. */
    @Nullable Days read() {
        final List<Days> days = jdbc.query(
                "SELECT built_from, built_through FROM rollup_progress WHERE rollup = ?",
                (row, number) -> new Days(row.getObject(1, LocalDate.class), row.getObject(2, LocalDate.class)),
                EVENTS_DAILY);
        return days.isEmpty() ? null : days.getFirst();
    }

    /**
     * Records that a day is built. Days must be built in order, starting at most one day after the last built day,
     * so the range stays without gaps.
     *
     * @param day the built day
     */
    void built(final LocalDate day) {
        jdbc.update("""
                INSERT INTO rollup_progress (rollup, built_from, built_through) VALUES (?, ?, ?)
                ON CONFLICT (rollup) DO UPDATE SET built_from = LEAST(rollup_progress.built_from, EXCLUDED.built_from),
                    built_through = GREATEST(rollup_progress.built_through, EXCLUDED.built_through), updated_at = now()
                """, EVENTS_DAILY, day, day);
    }
}
