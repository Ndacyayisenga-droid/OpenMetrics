package com.openmetrics.stats;

import com.openmetrics.ClickHouse;
import com.openmetrics.Jobs;
import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collection;
import java.util.TreeSet;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.Objects;
import java.util.stream.Collectors;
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
 * Builds the rollup {@code breakdowns_daily} (docs/ARCHITECTURE.md section 8.4) as the job {@value #JOB}
 * ({@link Jobs}: one instance at a time), every {@code openmetrics.stats.rollup-interval}.
 *
 * <p>Like {@link DailyRollup} it builds closed days only, every closed day after the last built one plus the last
 * {@value DailyRollup#RECOMPUTED_DAYS} again; on the first run the last {@value DailyRollup#RECOMPUTED_DAYS}. A day
 * holds every {@link Dimension}: the pageviews of {@code events}, duplicates removed by {@code event_id} and bots
 * left out, grouped by each dimension's value. It is built into {@code breakdowns_daily_staging}, swapped in with
 * {@code REPLACE PARTITION}, and recorded in {@link RollupWindow} for each dimension ({@link Dimension#rollup()}).
 * A dimension added later starts with no built days, so the run goes back to the earliest day any dimension needs.
 */
@Component
@OnlyInRoles(Role.WORKER)
class BreakdownRollup {

    static final String JOB = "breakdowns-daily-rollup";

    /** How long one day's statements may take; longer than the ClickHouse timeout of requests. */
    private static final Duration DAY_TIMEOUT = Duration.ofMinutes(10);

    /** One {@code (dimension, value)} tuple per dimension, for {@code ARRAY JOIN}. */
    private static final String DIMENSIONS = Arrays.stream(Dimension.values())
            .map(dimension -> "('" + dimension.apiName() + "', toNullable(" + dimension.expression() + "))")
            .collect(Collectors.joining(", ", "[", "]"));

    private static final Logger LOG = LoggerFactory.getLogger(BreakdownRollup.class);

    private final JdbcTemplate clickHouse;

    private final RollupWindow window;

    private final Jobs jobs;

    private final Clock clock;

    @Autowired
    BreakdownRollup(@ClickHouse final DataSource clickHouse, final RollupWindow window, final Jobs jobs) {
        this(clickHouse, window, jobs, Clock.systemUTC());
    }

    BreakdownRollup(final DataSource clickHouse, final RollupWindow window, final Jobs jobs, final Clock clock) {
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

    /** Builds the closed days; {@link #run} calls it under the job's lock. */
    void build() {
        final LocalDate last = DailyRollup.lastClosedDay(clock.instant());
        LocalDate day = last.minusDays(DailyRollup.RECOMPUTED_DAYS - 1);
        for (final Dimension dimension : Dimension.values()) {
            final RollupWindow.@Nullable Days built = window.read(dimension.rollup());
            if (built != null && built.through().plusDays(1).isBefore(day)) {
                day = built.through().plusDays(1);
            }
        }
        final LocalDate first = day;
        for (; !day.isAfter(last); day = day.plusDays(1)) {
            buildOne(day);
            for (final Dimension dimension : Dimension.values()) {
                window.built(dimension.rollup(), day);
            }
        }
        LOG.info("Built breakdowns_daily for {} to {}", first, last);
    }

    /**
     * Builds the given days again if the rollup holds them, for example after a data deletion hid some of their
     * events; days the rollup does not hold are read from the raw events. Call it under the job's lock.
     *
     * @param days the local dates
     * @return the number of days built
     */
    int rebuild(final Collection<LocalDate> days) {
        int rebuilt = 0;
        for (final LocalDate day : new TreeSet<>(days)) {
            if (Arrays.stream(Dimension.values()).anyMatch(dimension -> {
                final RollupWindow.@Nullable Days built = window.read(dimension.rollup());
                return built != null && built.contains(day);
            })) {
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
        jdbc.update("ALTER TABLE breakdowns_daily_staging DROP PARTITION ID ?", partition);
        jdbc.update("INSERT INTO breakdowns_daily_staging (local_date, site_id, environment, dimension, value,"
                + " visitors, pageviews) SELECT local_date, site_id, environment, breakdown.1 AS dimension,"
                + " breakdown.2 AS value, uniqExact(visitor_id), uniqExact(event_id) FROM events ARRAY JOIN "
                + DIMENSIONS + " AS breakdown WHERE local_date = ? AND NOT is_bot AND name = 'pageview'"
                + " GROUP BY local_date, site_id, environment, dimension, value", day.toString());
        final long rows = Objects.requireNonNull(jdbc.queryForObject(
                "SELECT count() FROM breakdowns_daily_staging WHERE local_date = ?", Long.class, day.toString()));
        if (rows > 0) {
            jdbc.update("ALTER TABLE breakdowns_daily REPLACE PARTITION ID ? FROM breakdowns_daily_staging",
                    partition);
            jdbc.update("ALTER TABLE breakdowns_daily_staging DROP PARTITION ID ?", partition);
        } else {
            // No pageviews (left) that day; REPLACE PARTITION refuses an empty source.
            jdbc.update("ALTER TABLE breakdowns_daily DROP PARTITION ID ?", partition);
        }
    }
}
