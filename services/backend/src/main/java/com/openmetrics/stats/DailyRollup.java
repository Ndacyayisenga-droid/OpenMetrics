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
import java.time.ZoneOffset;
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
 * Builds the daily rollup {@code events_daily} (docs/ARCHITECTURE.md section 8.4) as the job {@value #JOB}
 * ({@link Jobs}: one instance at a time), every {@code openmetrics.stats.rollup-interval}.
 *
 * <p>Only closed days are built: days that have ended in every timezone, so no site can still receive events for
 * them. Each run builds every closed day after the last built one and recomputes the last
 * {@value #RECOMPUTED_DAYS} closed days. On the first run it builds the last {@value #RECOMPUTED_DAYS} closed days;
 * earlier days stay with the raw events. A day is built from {@code events} into {@code events_daily_staging},
 * duplicates removed by {@code event_id} and bots left out, then swapped in with {@code REPLACE PARTITION}, and
 * recorded in {@link RollupWindow}.
 */
@Component
@OnlyInRoles(Role.WORKER)
class DailyRollup {

    static final String JOB = "events-daily-rollup";

    static final int RECOMPUTED_DAYS = 7;

    /** How long one day's statements may take; longer than the ClickHouse timeout of requests. */
    private static final Duration DAY_TIMEOUT = Duration.ofMinutes(10);

    private static final Logger LOG = LoggerFactory.getLogger(DailyRollup.class);

    private final JdbcTemplate clickHouse;

    private final RollupWindow window;

    private final Jobs jobs;

    private final Clock clock;

    @Autowired
    DailyRollup(@ClickHouse final DataSource clickHouse, final RollupWindow window, final Jobs jobs) {
        this(clickHouse, window, jobs, Clock.systemUTC());
    }

    DailyRollup(final DataSource clickHouse, final RollupWindow window, final Jobs jobs, final Clock clock) {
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

    /** The last local date that has ended in every timezone (the latest is UTC-12) at the given time. */
    static LocalDate lastClosedDay(final Instant now) {
        return now.minus(Duration.ofHours(12)).atZone(ZoneOffset.UTC).toLocalDate().minusDays(1);
    }

    /** Builds the closed days; {@link #run} calls it under the job's lock. */
    void build() {
        final LocalDate last = lastClosedDay(clock.instant());
        final RollupWindow.@Nullable Days built = window.read();
        LocalDate day = last.minusDays(RECOMPUTED_DAYS - 1);
        if (built != null && built.through().plusDays(1).isBefore(day)) {
            day = built.through().plusDays(1);
        }
        final LocalDate first = day;
        for (; !day.isAfter(last); day = day.plusDays(1)) {
            buildOne(day);
            window.built(day);
        }
        LOG.info("Built events_daily for {} to {}", first, last);
    }

    /**
     * Builds the given days again if the rollup holds them, for example after a data deletion hid some of their
     * events; days the rollup does not hold are read from the raw events. Call it under the job's lock.
     *
     * @param days the local dates
     * @return the number of days built
     */
    int rebuild(final Collection<LocalDate> days) {
        final RollupWindow.@Nullable Days built = window.read();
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
        jdbc.update("ALTER TABLE events_daily_staging DROP PARTITION ID ?", partition);
        jdbc.update("""
                INSERT INTO events_daily_staging (local_date, site_id, environment, name, events, visitors)
                SELECT local_date, site_id, environment, name, uniqExact(event_id), uniqExactState(visitor_id)
                FROM events WHERE local_date = ? AND NOT is_bot
                GROUP BY local_date, site_id, environment, name
                """, day.toString());
        final long groups = Objects.requireNonNull(jdbc.queryForObject(
                "SELECT count() FROM events_daily_staging WHERE local_date = ?", Long.class, day.toString()));
        if (groups > 0) {
            jdbc.update("ALTER TABLE events_daily REPLACE PARTITION ID ? FROM events_daily_staging", partition);
            jdbc.update("ALTER TABLE events_daily_staging DROP PARTITION ID ?", partition);
        } else {
            // No events (left) that day; REPLACE PARTITION refuses an empty source.
            jdbc.update("ALTER TABLE events_daily DROP PARTITION ID ?", partition);
        }
    }
}
