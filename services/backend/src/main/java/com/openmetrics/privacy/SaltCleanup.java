package com.openmetrics.privacy;

import com.openmetrics.Jobs;
import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Deletes visitor-hashing salts (docs/ARCHITECTURE.md sections 6.1, 6.3 and 9.3): a site keeps the salt of its
 * previous local date only during ingest's midnight carry-over window ({@value #CARRY_OVER_MINUTES} minutes after
 * local midnight) plus a margin of {@value #MARGIN_MINUTES} minutes, then only the salt of its current date. So a
 * stored {@code visitor_id} cannot be recomputed from an IP address and user agent once its day has ended and this job
 * has run after the margin. Runs in the worker role every {@code openmetrics.privacy.salt-cleanup-interval},
 * starting that long after startup, as the job {@value #JOB} ({@link Jobs}: one instance at a time).
 */
@Component
@OnlyInRoles(Role.WORKER)
class SaltCleanup {

    static final String JOB = "salt-cleanup";

    /** Ingest's midnight carry-over window, during which it hashes with the previous day's salt too. */
    static final int CARRY_OVER_MINUTES = 30;

    /** How long after that window the previous day's salt is still kept, for requests in flight. */
    static final int MARGIN_MINUTES = 15;

    private static final Duration KEPT_AFTER_MIDNIGHT = Duration.ofMinutes(CARRY_OVER_MINUTES + MARGIN_MINUTES);

    private static final Logger LOG = LoggerFactory.getLogger(SaltCleanup.class);

    private final JdbcTemplate jdbc;

    private final Jobs jobs;

    private final Clock clock;

    @Autowired
    SaltCleanup(final JdbcTemplate jdbc, final Jobs jobs) {
        this(jdbc, jobs, Clock.systemUTC());
    }

    SaltCleanup(final JdbcTemplate jdbc, final Jobs jobs, final Clock clock) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
        this.jobs = Objects.requireNonNull(jobs, "jobs must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Scheduled(fixedDelayString = "${openmetrics.privacy.salt-cleanup-interval:15m}",
            initialDelayString = "${openmetrics.privacy.salt-cleanup-interval:15m}")
    void run() {
        jobs.run(JOB, Duration.ofMinutes(10), () -> LOG.info("Deleted {} expired visitor salts", deleteExpired()));
    }

    /**
     * Deletes every salt older than the current local date of its site, except the previous date's during the first
     * {@value #CARRY_OVER_MINUTES} + {@value #MARGIN_MINUTES} minutes of the current one. The local dates are computed
     * per timezone, as ingest computes them: a timezone Java does not know counts as UTC.
     *
     * @return the number of salts deleted
     */
    int deleteExpired() {
        final List<String> timezones = jdbc.queryForList(
                "SELECT DISTINCT s.timezone FROM daily_salts d JOIN sites s ON s.id = d.site_id", String.class);
        int deleted = 0;
        for (final String timezone : timezones) {
            final ZoneId zone = zone(timezone);
            final LocalDate today = LocalDate.now(clock.withZone(zone));
            final boolean inCarryOver = clock.instant().isBefore(today.atStartOfDay(zone).plus(KEPT_AFTER_MIDNIGHT)
                    .toInstant());
            final LocalDate oldestKept = inCarryOver ? today.minusDays(1) : today;
            deleted += jdbc.update("""
                    DELETE FROM daily_salts d USING sites s
                    WHERE s.id = d.site_id AND s.timezone = ? AND d.local_date < ?
                    """, timezone, oldestKept);
        }
        return deleted;
    }

    private static ZoneId zone(final String timezone) {
        try {
            return ZoneId.of(timezone);
        } catch (final DateTimeException exception) {
            return ZoneOffset.UTC;
        }
    }
}
