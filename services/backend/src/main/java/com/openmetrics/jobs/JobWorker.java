package com.openmetrics.jobs;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.SmartLifecycle;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Runs due jobs with their {@link JobHandler} (ADR 021). Loaded in the worker role.
 *
 * <p>Every {@code poll-interval} it claims up to as many due jobs as it has free slots ({@code concurrency}), with
 * {@code FOR UPDATE SKIP LOCKED}, so several instances never claim the same job. It claims only types it has a handler
 * for: during a deploy an older instance leaves new job types to the newer one. A claim is a random token and a lease,
 * which the worker renews while the job runs; if its instance stops, the lease lapses and the job is claimed again,
 * counting as an attempt. A failed attempt is retried after a delay that doubles each time, with jitter; the last
 * failed attempt fails the job and is logged as an error, which error tracking reports.
 *
 * <p>Metrics: {@value #DURATION} (tags {@code type}, {@code outcome}: {@code success}, {@code retry} or
 * {@code failure}) and {@value #DUE} (queued jobs that are due).
 */
@Component
@OnlyInRoles(Role.WORKER)
class JobWorker implements SmartLifecycle {

    static final String DURATION = "openmetrics.jobs.duration";

    static final String DUE = "openmetrics.jobs.due";

    /** How long a stopping worker waits for running jobs; below the server's shutdown phase timeout of 30 s. */
    private static final Duration SHUTDOWN_WAIT = Duration.ofSeconds(20);

    private static final Logger LOG = LoggerFactory.getLogger(JobWorker.class);

    private final JdbcTemplate jdbc;

    private final JsonMapper json;

    private final JobsProperties properties;

    private final MeterRegistry meters;

    private final Map<String, JobHandler> handlers;

    private final String types;

    /** The claim token of every running job. */
    private final Map<String, UUID> claims = new ConcurrentHashMap<>();

    private final AtomicInteger active = new AtomicInteger();

    private final AtomicLong due = new AtomicLong();

    private volatile boolean running;

    private ScheduledExecutorService scheduler;

    private ExecutorService executor;

    @Autowired
    JobWorker(final JdbcTemplate jdbc, final JsonMapper json, final JobsProperties properties,
            final MeterRegistry meters, final List<JobHandler> handlers) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
        this.json = Objects.requireNonNull(json, "json must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.meters = Objects.requireNonNull(meters, "meters must not be null");
        this.handlers = byType(handlers);
        this.types = String.join(",", this.handlers.keySet());
        Gauge.builder(DUE, due, AtomicLong::get).description("Queued jobs that are due").register(meters);
    }

    static Map<String, JobHandler> byType(final List<JobHandler> handlers) {
        final Map<String, JobHandler> byType = new HashMap<>();
        for (final JobHandler handler : handlers) {
            final String type = JobRequest.requireValidType(handler.type());
            if (byType.putIfAbsent(type, handler) != null) {
                throw new IllegalStateException("Two job handlers have the type " + type);
            }
        }
        return Map.copyOf(byType);
    }

    /**
     * Returns the wait before the next attempt of a job whose given attempt failed: {@code retry-delay} doubled for
     * every attempt after the first, at most {@code max-retry-delay}, then between half of it and all of it.
     *
     * @param failedAttempt the attempt that failed, from 1
     * @param random a number from 0 (inclusive) to 1 (exclusive)
     * @return the wait
     */
    Duration retryDelay(final int failedAttempt, final double random) {
        final long base = properties.retryDelay().toMillis();
        final long max = properties.maxRetryDelay().toMillis();
        final int doublings = Math.min(Math.max(failedAttempt - 1, 0), 40);
        final long delay = base > max >> doublings ? max : Math.min(max, base << doublings);
        return Duration.ofMillis((long) (delay * (0.5 + random / 2)));
    }

    @Override
    public void start() {
        running = true;
        scheduler = Executors.newScheduledThreadPool(2, Thread.ofPlatform().name("jobs-scheduler-", 0).factory());
        executor = Executors.newFixedThreadPool(properties.concurrency(), Thread.ofPlatform().name("job-", 0).factory());
        final long poll = properties.pollInterval().toMillis();
        final long renew = Math.max(properties.lease().toMillis() / 3, 100);
        scheduler.scheduleWithFixedDelay(this::pollSafely, poll, poll, TimeUnit.MILLISECONDS);
        scheduler.scheduleWithFixedDelay(this::renewSafely, renew, renew, TimeUnit.MILLISECONDS);
        LOG.info("Job worker started for the types {}", handlers.keySet());
    }

    @Override
    public void stop() {
        running = false;
        if (scheduler == null) {
            return;
        }
        executor.shutdown();
        try {
            if (!executor.awaitTermination(SHUTDOWN_WAIT.toMillis(), TimeUnit.MILLISECONDS)) {
                LOG.warn("Job worker stopped with {} jobs still running; they are claimed again after their lease",
                        claims.size());
                executor.shutdownNow();
            }
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            executor.shutdownNow();
        }
        scheduler.shutdownNow();
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    private void pollSafely() {
        try {
            poll();
        } catch (final RuntimeException exception) {
            LOG.warn("Job worker could not look for due jobs", exception);
        }
    }

    private void renewSafely() {
        try {
            renew();
        } catch (final RuntimeException exception) {
            LOG.warn("Job worker could not renew its claims", exception);
        }
    }

    /** Fails jobs whose last attempt lost its lease, then claims and starts as many due jobs as there are free slots. */
    void poll() {
        if (!running || handlers.isEmpty()) {
            return;
        }
        failAbandoned();
        due.set(countDue());
        int free;
        while (running && (free = properties.concurrency() - active.get()) > 0) {
            final List<Claim> claimed = claim(free);
            claimed.forEach(this::start);
            if (claimed.size() < free) {
                return;
            }
        }
    }

    private void failAbandoned() {
        jdbc.query("""
                UPDATE jobs SET status = 'failed', finished_at = now(), locked_by = NULL, locked_until = NULL,
                       last_error = 'lease expired'
                WHERE status = 'running' AND locked_until < now() AND attempts >= max_attempts
                  AND type = ANY (string_to_array(?, ','))
                RETURNING id, type, attempts""", row -> {
            LOG.error("Job {} ({}) failed: its instance stopped during its last attempt (attempt {})",
                    row.getObject("id", UUID.class), row.getString("type"), row.getInt("attempts"));
        }, types);
    }

    private long countDue() {
        final Long count = jdbc.queryForObject("""
                SELECT count(*) FROM jobs
                WHERE status = 'queued' AND run_at <= now() AND type = ANY (string_to_array(?, ','))""",
                Long.class, types);
        return count == null ? 0 : count;
    }

    /** A claimed job with its claim, the {@code locked_by} value: a random token per poll and the job's id. */
    private record Claim(Job job, String token) {
    }

    private List<Claim> claim(final int limit) {
        final String token = UUID.randomUUID().toString();
        final List<Claim> claimed = jdbc.query("""
                WITH due AS (
                    SELECT id FROM jobs
                    WHERE type = ANY (string_to_array(?, ','))
                      AND ((status = 'queued' AND run_at <= now()) OR (status = 'running' AND locked_until < now()))
                    ORDER BY run_at, created_at
                    LIMIT ?
                    FOR UPDATE SKIP LOCKED)
                UPDATE jobs j SET status = 'running', attempts = j.attempts + 1, locked_by = ? || ':' || j.id,
                       locked_until = now() + make_interval(secs => ?), started_at = now()
                FROM due WHERE j.id = due.id
                RETURNING j.id, j.type, j.payload::text AS payload, j.attempts, j.max_attempts""",
                (row, number) -> {
                    final UUID id = row.getObject("id", UUID.class);
                    return new Claim(new Job(id, row.getString("type"), json.readTree(row.getString("payload")),
                            row.getInt("attempts"), row.getInt("max_attempts")), token + ":" + id);
                },
                types, limit, token, properties.lease().toMillis() / 1000.0);
        claimed.forEach(claim -> claims.put(claim.token(), claim.job().id()));
        return claimed;
    }

    private void start(final Claim claimed) {
        final Job job = claimed.job();
        final String claim = claimed.token();
        active.incrementAndGet();
        try {
            executor.execute(() -> run(job, claim));
        } catch (final RuntimeException exception) {
            // The executor is shutting down: leave the job to its lease.
            active.decrementAndGet();
            claims.remove(claim);
        }
    }

    private void run(final Job job, final String claim) {
        final long start = System.nanoTime();
        String outcome = "success";
        MDC.put("job_id", job.id().toString());
        try {
            handlers.get(job.type()).handle(job);
            finish(job, claim, "UPDATE jobs SET status = 'succeeded', finished_at = now(), locked_by = NULL, "
                    + "locked_until = NULL WHERE id = ? AND locked_by = ?", job.id(), claim);
            LOG.info("Job {} ({}) succeeded on attempt {}", job.id(), job.type(), job.attempt());
        } catch (final Throwable exception) {
            outcome = failed(job, claim, exception);
            if (exception instanceof VirtualMachineError error) {
                throw error;
            }
            if (exception instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
        } finally {
            claims.remove(claim);
            active.decrementAndGet();
            MDC.remove("job_id");
            Timer.builder(DURATION).tag("type", job.type()).tag("outcome", outcome).register(meters)
                    .record(Duration.ofNanos(System.nanoTime() - start));
        }
    }

    private String failed(final Job job, final String claim, final Throwable exception) {
        final String error = exception.getClass().getName();
        if (job.lastAttempt()) {
            finish(job, claim, "UPDATE jobs SET status = 'failed', finished_at = now(), locked_by = NULL, "
                    + "locked_until = NULL, last_error = ? WHERE id = ? AND locked_by = ?", error, job.id(), claim);
            LOG.error("Job {} ({}) failed after {} attempts", job.id(), job.type(), job.attempt(), exception);
            return "failure";
        }
        final Duration delay = retryDelay(job.attempt(), ThreadLocalRandom.current().nextDouble());
        finish(job, claim, "UPDATE jobs SET status = 'queued', run_at = now() + make_interval(secs => ?), "
                + "locked_by = NULL, locked_until = NULL, last_error = ? WHERE id = ? AND locked_by = ?",
                delay.toMillis() / 1000.0, error, job.id(), claim);
        LOG.warn("Job {} ({}) attempt {} of {} failed; retrying in {} s", job.id(), job.type(), job.attempt(),
                job.maxAttempts(), delay.toSeconds(), exception);
        return "retry";
    }

    private void finish(final Job job, final String claim, final String sql, final Object... arguments) {
        if (jdbc.update(sql, arguments) == 0) {
            // The lease lapsed during the run and another worker claimed the job: its result counts.
            LOG.warn("Job {} ({}) lost its claim {} before it finished", job.id(), job.type(), claim);
        }
    }

    /** Extends the lease of every job this worker runs. */
    void renew() {
        if (claims.isEmpty()) {
            return;
        }
        jdbc.update("""
                UPDATE jobs SET locked_until = now() + make_interval(secs => ?)
                WHERE status = 'running' AND locked_by = ANY (string_to_array(?, ','))""",
                properties.lease().toMillis() / 1000.0, String.join(",", claims.keySet()));
    }
}
