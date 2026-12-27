package com.openmetrics.stats;

import com.openmetrics.ClickHouse;
import com.openmetrics.Jobs;
import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.TreeSet;
import java.time.format.DateTimeFormatter;
import java.util.Objects;
import javax.sql.DataSource;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Builds the table {@code sessions} (docs/ARCHITECTURE.md sections 6.3 and 8.4) as the job {@value #JOB}
 * ({@link Jobs}: one instance at a time), every {@code openmetrics.stats.rollup-interval}.
 *
 * <p>A start date is built once the day after it has ended in every timezone too ({@link #lastBuildableDay}), so
 * the sessions that go on past its midnight are complete. Each run builds every such date after the last built one
 * and recomputes the last {@value DailyRollup#RECOMPUTED_DAYS}; on the first run it builds the last
 * {@value DailyRollup#RECOMPUTED_DAYS}, and earlier dates are computed from the raw events when asked for. A date is
 * built with {@link SessionsSql} into {@code sessions_staging}, swapped in with {@code REPLACE PARTITION} and
 * recorded in {@link RollupWindow} as the rollup {@value RollupWindow#SESSIONS}.
 */
@Component
@OnlyInRoles(Role.WORKER)
class SessionRollup {

    static final String JOB = "sessions-rollup";

    /** How long one day's statements may take; longer than the ClickHouse timeout of requests. */
    private static final Duration DAY_TIMEOUT = Duration.ofMinutes(10);

    private static final Logger LOG = LoggerFactory.getLogger(SessionRollup.class);

    private final JdbcTemplate clickHouse;

    private final RollupWindow window;

    private final Jobs jobs;

    private final Clock clock;

    @Autowired
    SessionRollup(@ClickHouse final DataSource clickHouse, final RollupWindow window, final Jobs jobs) {
        this(clickHouse, window, jobs, Clock.systemUTC());
    }

    SessionRollup(final DataSource clickHouse, final RollupWindow window, final Jobs jobs, final Clock clock) {
        this.clickHouse = new JdbcTemplate(Objects.requireNonNull(clickHouse, "clickHouse must not be null"));
        this.window = Objects.requireNonNull(window, "window must not be null");
        this.jobs = Objects.requireNonNull(jobs, "jobs must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Scheduled(fixedDelayString = "${openmetrics.stats.rollup-interval:1h}",
            initialDelayString = "${openmetrics.stats.rollup-interval:1h}")
    void run() {
        jobs.run(JOB, Duration.ofHours(1), this::build);
    }

    /** The last start date whose next day has ended in every timezone at the given time. */
    static LocalDate lastBuildableDay(final Instant now) {
        return DailyRollup.lastClosedDay(now).minusDays(1);
    }

    /** Builds the dates; {@link #run} calls it under the job's lock. */
    void build() {
        final LocalDate last = lastBuildableDay(clock.instant());
        final RollupWindow.@Nullable Days built = window.read(RollupWindow.SESSIONS);
        LocalDate day = last.minusDays(DailyRollup.RECOMPUTED_DAYS - 1);
        if (built != null && built.through().plusDays(1).isBefore(day)) {
            day = built.through().plusDays(1);
        }
        final LocalDate first = day;
        for (; !day.isAfter(last); day = day.plusDays(1)) {
            buildOne(day);
            window.built(RollupWindow.SESSIONS, day);
        }
        LOG.info("Built sessions for {} to {}", first, last);
    }

    /**
     * Builds the given days again if the rollup holds them, for example after a data deletion hid some of their
     * events; days the rollup does not hold are read from the raw events. Call it under the job's lock.
     *
     * @param days the local dates
     * @return the number of days built
     */
    int rebuild(final Collection<LocalDate> days) {
        final RollupWindow.@Nullable Days built = window.read(RollupWindow.SESSIONS);
        int rebuilt = 0;
        for (final LocalDate day : new TreeSet<>(days)) {
            if (built != null && built.contains(day)) {
                buildOne(day);
                rebuilt++;
            }
        }
        return rebuilt;
    }

    private void buildOne(final LocalDate day) {
        clickHouse.execute((ConnectionCallback<Void>) connection -> {
            connection.setNetworkTimeout(Runnable::run, Math.toIntExact(DAY_TIMEOUT.toMillis()));
            buildDay(new JdbcTemplate(new SingleConnectionDataSource(connection, true)), day);
            return null;
        });
    }

    private static void buildDay(final JdbcTemplate jdbc, final LocalDate day) {
        final String partition = day.format(DateTimeFormatter.BASIC_ISO_DATE);
        // Left over if an earlier run stopped halfway.
        jdbc.update("ALTER TABLE sessions_staging DROP PARTITION ID ?", partition);
        final StatsQueries.Query sessions = SessionsSql.sessions(null, day, day);
        jdbc.update("INSERT INTO sessions_staging (local_date" + SessionsSql.COLUMNS.substring("start_date".length())
                + ") " + sessions.sql(), sessions.parameters().toArray());
        final long rows = Objects.requireNonNull(jdbc.queryForObject(
                "SELECT count() FROM sessions_staging WHERE local_date = ?", Long.class, day.toString()));
        if (rows > 0) {
            jdbc.update("ALTER TABLE sessions REPLACE PARTITION ID ? FROM sessions_staging", partition);
            jdbc.update("ALTER TABLE sessions_staging DROP PARTITION ID ?", partition);
        } else {
            // No sessions (left) that day; REPLACE PARTITION refuses an empty source.
            jdbc.update("ALTER TABLE sessions DROP PARTITION ID ?", partition);
        }
    }
}
