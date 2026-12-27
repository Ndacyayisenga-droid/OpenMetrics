package com.openmetrics.jobs;

import com.openmetrics.Jobs;
import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import java.time.Duration;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Deletes finished jobs older than {@code openmetrics.jobs.retention}, which frees their keys. Runs in the worker role
 * every {@code openmetrics.jobs.cleanup-interval} as the scheduled task {@value #TASK} ({@link Jobs}: one instance at
 * a time).
 */
@Component
@OnlyInRoles(Role.WORKER)
class JobCleanup {

    static final String TASK = "job-cleanup";

    private static final Logger LOG = LoggerFactory.getLogger(JobCleanup.class);

    private final JdbcTemplate jdbc;

    private final Jobs jobs;

    private final JobsProperties properties;

    JobCleanup(final JdbcTemplate jdbc, final Jobs jobs, final JobsProperties properties) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
        this.jobs = Objects.requireNonNull(jobs, "jobs must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
    }

    @Scheduled(fixedDelayString = "${openmetrics.jobs.cleanup-interval:6h}",
            initialDelayString = "${openmetrics.jobs.cleanup-interval:6h}")
    void run() {
        jobs.run(TASK, Duration.ofMinutes(10), () -> LOG.info("Deleted {} finished jobs", deleteFinished()));
    }

    /**
     * Deletes the jobs that finished longer ago than the retention period.
     *
     * @return how many were deleted
     */
    int deleteFinished() {
        return jdbc.update("""
                DELETE FROM jobs
                WHERE status IN ('succeeded', 'failed', 'cancelled')
                  AND finished_at < now() - make_interval(secs => ?)""",
                (double) properties.retention().toSeconds());
    }
}
