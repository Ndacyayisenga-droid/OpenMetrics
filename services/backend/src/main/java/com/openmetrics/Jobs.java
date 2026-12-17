package com.openmetrics;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Clock;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import net.javacrumbs.shedlock.core.LockConfiguration;
import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.core.SimpleLock;
import net.javacrumbs.shedlock.provider.jdbctemplate.JdbcTemplateLockProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Runs scheduled tasks (docs/ARCHITECTURE.md section 12, ADR 012): each run holds a lock in PostgreSQL (ShedLock,
 * table {@code shedlock}), so two instances never run the same task at once; an instance that finds the task locked
 * skips that run. Every run gets a short run id, is logged with its outcome and duration, and is timed in the metric
 * {@value #METRIC} (tags {@code job} and {@code outcome}: {@code success} or {@code failure}). A failure is logged as
 * an error, which is what error tracking reports, and does not stop later runs.
 *
 * <p>Call it from a {@code @Scheduled} method of a component marked with {@link OnlyInRoles}. Tasks must be idempotent:
 * a lock held longer than {@code lockAtMostFor} (a crashed instance) is released, and the task may then run again.
 */
@Component
public class Jobs {

    /** The timer of every run. */
    public static final String METRIC = "openmetrics.job.duration";

    private static final Logger LOG = LoggerFactory.getLogger(Jobs.class);

    private final LockProvider locks;

    private final MeterRegistry meters;

    private final Clock clock;

    @Autowired
    Jobs(final JdbcTemplate jdbc, final MeterRegistry meters) {
        this(new JdbcTemplateLockProvider(JdbcTemplateLockProvider.Configuration.builder()
                .withJdbcTemplate(jdbc)
                .usingDbTime()
                .build()), meters, Clock.systemUTC());
    }

    Jobs(final LockProvider locks, final MeterRegistry meters, final Clock clock) {
        this.locks = Objects.requireNonNull(locks, "locks must not be null");
        this.meters = Objects.requireNonNull(meters, "meters must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * Runs a task unless another instance runs it.
     *
     * @param name the task's name, also the lock's name; at most 64 characters
     * @param lockAtMostFor how long the lock is held if the instance crashes; longer than a run ever takes
     * @param task the task
     * @return whether the task ran (successfully or not); {@code false} if it was locked or the lock could not be
     *     taken
     */
    public boolean run(final String name, final Duration lockAtMostFor, final Runnable task) {
        Objects.requireNonNull(name, "name must not be null");
        Objects.requireNonNull(lockAtMostFor, "lockAtMostFor must not be null");
        Objects.requireNonNull(task, "task must not be null");
        final Optional<SimpleLock> lock;
        try {
            lock = locks.lock(new LockConfiguration(clock.instant(), name, lockAtMostFor, Duration.ZERO));
        } catch (final RuntimeException exception) {
            LOG.warn("Job {} skipped: its lock could not be taken", name, exception);
            return false;
        }
        if (lock.isEmpty()) {
            LOG.debug("Job {} skipped: another instance runs it", name);
            return false;
        }
        final String run = UUID.randomUUID().toString().substring(0, 8);
        final long start = System.nanoTime();
        String outcome = "success";
        LOG.debug("Job {} run {} started", name, run);
        try {
            task.run();
        } catch (final RuntimeException exception) {
            outcome = "failure";
            LOG.error("Job {} run {} failed", name, run, exception);
        } finally {
            unlock(name, lock.get());
            final Duration duration = Duration.ofNanos(System.nanoTime() - start);
            Timer.builder(METRIC).tag("job", name).tag("outcome", outcome).register(meters).record(duration);
            LOG.info("Job {} run {} finished: {} in {} ms", name, run, outcome, duration.toMillis());
        }
        return true;
    }

    private static void unlock(final String name, final SimpleLock lock) {
        try {
            lock.unlock();
        } catch (final RuntimeException exception) {
            // The lock then expires after lockAtMostFor.
            LOG.warn("Job {}: its lock could not be released", name, exception);
        }
    }
}
