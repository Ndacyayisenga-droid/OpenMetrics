package com.openmetrics.jobs;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * The job runner against PostgreSQL: retries, failures, lapsed claims, several workers, keys and cleanup. The test
 * handlers' types start with {@code test-}, so the workers of other test contexts, which have no handler for them,
 * leave these jobs alone.
 */
@SpringBootTest(properties = {
        "openmetrics.jobs.poll-interval=50ms",
        "openmetrics.jobs.retry-delay=100ms",
        "openmetrics.jobs.max-retry-delay=200ms",
        "openmetrics.jobs.lease=2s",
        "openmetrics.jobs.max-attempts=3"})
@ExtendWith(OutputCaptureExtension.class)
class JobRunnerIntegrationTests extends AbstractIntegrationTest {

    private static final Duration WAIT = Duration.ofSeconds(20);

    /** A job type that only the manual workers of single tests handle, never the application's worker. */
    private static final String MANUAL_TYPE = "test-manual";

    @Autowired
    private JobQueue queue;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private JsonMapper json;

    @Autowired
    private JobsProperties properties;

    @Autowired
    private MeterRegistry meters;

    @Autowired
    private JobCleanup cleanup;

    @Autowired
    private List<JobHandler> handlers;

    @Autowired
    private Handlers runs;

    @Test
    void shouldRunAJobOnceWithItsPayload() {
        // GIVEN
        final UUID id = queue.enqueue("test-succeeding", Map.of("site", "a", "rows", 3));

        // WHEN
        awaitStatus(id, JobStatus.SUCCEEDED);

        // THEN
        final JobInfo job = queue.find(id).orElseThrow();
        assertThat(job.attempts()).as("attempts").isEqualTo(1);
        assertThat(job.startedAt()).as("started").isNotNull();
        assertThat(job.finishedAt()).as("finished").isNotNull();
        assertThat(job.lastError()).as("last error").isNull();
        assertThat(runs.count(id)).as("runs").isEqualTo(1);
        assertThat(runs.payloads.get(id)).as("payload").isEqualTo("{\"rows\":3,\"site\":\"a\"}");
        assertThat(jdbc.queryForObject("SELECT locked_by IS NULL AND locked_until IS NULL FROM jobs WHERE id = ?",
                Boolean.class, id)).as("claim released").isTrue();
    }

    @Test
    void shouldRetryAFailedAttemptUntilItSucceeds() {
        // GIVEN a job that fails twice
        final UUID id = queue.enqueue("test-flaky", null);

        // WHEN
        awaitStatus(id, JobStatus.SUCCEEDED);

        // THEN
        final JobInfo job = queue.find(id).orElseThrow();
        assertThat(job.attempts()).as("attempts").isEqualTo(3);
        assertThat(job.lastError()).as("the last failure's class, not its message")
                .isEqualTo(IllegalStateException.class.getName());
        assertThat(meters.find(JobWorker.DURATION).tags("type", "test-flaky", "outcome", "retry").timer().count())
                .as("retries timed").isGreaterThanOrEqualTo(2);
        assertThat(meters.find(JobWorker.DURATION).tags("type", "test-flaky", "outcome", "success").timer().count())
                .as("success timed").isGreaterThanOrEqualTo(1);
    }

    @Test
    void shouldFailAJobAfterItsLastAttemptAndReportIt(final CapturedOutput output) {
        // GIVEN
        final UUID id = queue.enqueue("test-failing", null);

        // WHEN
        awaitStatus(id, JobStatus.FAILED);

        // THEN
        final JobInfo job = queue.find(id).orElseThrow();
        assertThat(job.attempts()).as("attempts: the configured default").isEqualTo(3);
        assertThat(runs.count(id)).as("runs").isEqualTo(3);
        assertThat(job.finishedAt()).as("finished").isNotNull();
        assertThat(output).as("logged as an error, which error tracking reports")
                .contains("ERROR")
                .contains("Job " + id + " (test-failing) failed after 3 attempts");
        assertThat(jdbc.queryForObject("SELECT last_error FROM jobs WHERE id = ?", String.class, id))
                .as("no message in the table").doesNotContain("secret");
    }

    @Test
    void shouldHonourTheAttemptsOfTheRequest() {
        // WHEN
        final UUID id = queue.enqueue(JobRequest.of("test-failing", null).withMaxAttempts(1));
        awaitStatus(id, JobStatus.FAILED);

        // THEN
        assertThat(queue.find(id).orElseThrow().attempts()).isEqualTo(1);
    }

    @Test
    void shouldWaitUntilAJobIsDue() throws InterruptedException {
        // GIVEN
        final UUID id = queue.enqueue(JobRequest.of("test-succeeding", null).withRunAt(Instant.now().plusSeconds(3600)));

        // WHEN
        Thread.sleep(500);

        // THEN
        assertThat(queue.find(id).orElseThrow().status()).isEqualTo(JobStatus.QUEUED);
        assertThat(runs.count(id)).isZero();
    }

    @Test
    void shouldClaimAgainAJobWhoseInstanceStopped() {
        // GIVEN a job claimed by an instance that stopped during its first attempt
        final UUID id = insert("test-succeeding", "running", 1, 3, "dead-instance", "now() - interval '1 second'");

        // WHEN
        awaitStatus(id, JobStatus.SUCCEEDED);

        // THEN
        assertThat(queue.find(id).orElseThrow().attempts()).as("the lapsed attempt counts").isEqualTo(2);
        assertThat(runs.count(id)).as("runs here").isEqualTo(1);
    }

    @Test
    void shouldNotTakeAJobWhoseClaimIsStillValid() throws InterruptedException {
        // GIVEN a job another live instance runs
        final UUID id = insert("test-succeeding", "running", 1, 3, "live-instance", "now() + interval '1 hour'");

        // WHEN
        Thread.sleep(500);

        // THEN
        assertThat(queue.find(id).orElseThrow().status()).isEqualTo(JobStatus.RUNNING);
        assertThat(runs.count(id)).isZero();
    }

    @Test
    void shouldFailAJobWhoseLastAttemptWasAbandoned(final CapturedOutput output) {
        // GIVEN
        final UUID id = insert("test-succeeding", "running", 3, 3, "dead-instance", "now() - interval '1 second'");

        // WHEN
        awaitStatus(id, JobStatus.FAILED);

        // THEN
        assertThat(queue.find(id).orElseThrow().lastError()).isEqualTo("lease expired");
        assertThat(runs.count(id)).isZero();
        assertThat(output).contains("Job " + id + " (test-succeeding) failed: its instance stopped");
    }

    @Test
    void shouldRenewTheClaimOfALongJob() {
        // GIVEN a job that runs longer than the lease of 2 s
        final UUID id = queue.enqueue("test-slow", null);

        // WHEN
        awaitStatus(id, JobStatus.SUCCEEDED);

        // THEN nobody claimed it again
        assertThat(queue.find(id).orElseThrow().attempts()).isEqualTo(1);
        assertThat(runs.count(id)).isEqualTo(1);
    }

    @Test
    void shouldLeaveJobsWithoutAHandlerQueued() throws InterruptedException {
        // GIVEN
        final UUID id = queue.enqueue("test-nobody", null);

        // WHEN
        Thread.sleep(500);

        // THEN
        final JobInfo job = queue.find(id).orElseThrow();
        assertThat(job.status()).isEqualTo(JobStatus.QUEUED);
        assertThat(job.attempts()).isZero();
    }

    @Test
    void shouldRunEveryJobExactlyOnceWithTwoWorkers() {
        // GIVEN a second worker on the same database
        final JobWorker second = new JobWorker(jdbc, json, properties, new SimpleMeterRegistry(), handlers);
        second.start();
        try {
            // WHEN
            final List<UUID> ids = new ArrayList<>();
            for (int i = 0; i < 40; i++) {
                ids.add(queue.enqueue("test-counting", null));
            }
            await(() -> ids.stream().allMatch(id -> status(id) == JobStatus.SUCCEEDED), "all 40 jobs succeeded");

            // THEN
            assertThat(ids).allSatisfy(id -> assertThat(runs.count(id)).as("runs of %s", id).isEqualTo(1));
            assertThat(ids).allSatisfy(id -> assertThat(queue.find(id).orElseThrow().attempts()).isEqualTo(1));
        } finally {
            second.stop();
        }
    }

    @Test
    void shouldSkipAJobAnotherWorkerIsClaiming() throws Exception {
        // GIVEN a job whose row another worker has locked in its claim transaction. Its type has a handler in this
        // test's worker only, so the application's own worker, which polls every 50 ms, cannot claim it first.
        final UUID id = queue.enqueue(MANUAL_TYPE, null);
        final JobsProperties manual = new JobsProperties(Duration.ofHours(1), 4, properties.lease(),
                properties.retryDelay(), properties.maxRetryDelay(), properties.maxAttempts(), properties.retention());
        final JobHandler handler = new JobHandler() {
            @Override
            public String type() {
                return MANUAL_TYPE;
            }

            @Override
            public void handle(final Job job) {
                runs.record(job);
            }
        };
        final JobWorker worker = new JobWorker(jdbc, json, manual, new SimpleMeterRegistry(), List.of(handler));
        worker.start();
        try {
            try (Connection other = dataSource.getConnection()) {
                other.setAutoCommit(false);
                try (PreparedStatement lock = other.prepareStatement("SELECT id FROM jobs WHERE id = ? FOR UPDATE")) {
                    lock.setObject(1, id);
                    lock.executeQuery().close();
                }
                try {
                    // WHEN
                    final CompletableFuture<Void> poll = CompletableFuture.runAsync(worker::poll);

                    // THEN the claim neither waits for the lock nor takes the job
                    poll.get(5, TimeUnit.SECONDS);
                    assertThat(status(id)).isEqualTo(JobStatus.QUEUED);
                } finally {
                    other.rollback();
                }
            }

            // WHEN the lock is released
            worker.poll();

            // THEN the next poll claims and runs it once
            awaitStatus(id, JobStatus.SUCCEEDED);
            assertThat(runs.count(id)).isEqualTo(1);
        } finally {
            worker.stop();
        }
    }

    @Test
    void shouldEnqueueAKeyOnce() {
        // GIVEN
        final String key = "test-key-" + UUID.randomUUID();
        final JobRequest request = JobRequest.of("test-succeeding", null).withKey(key);

        // WHEN
        final UUID first = queue.enqueue(request);
        final UUID second = queue.enqueue(request);

        // THEN
        assertThat(second).isEqualTo(first);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM jobs WHERE key = ?", Integer.class, key)).isEqualTo(1);
    }

    @Test
    void shouldCancelOnlyAQueuedJob() {
        // GIVEN
        final UUID queued = queue.enqueue(JobRequest.of("test-succeeding", null)
                .withRunAt(Instant.now().plusSeconds(3600)));
        final UUID done = queue.enqueue("test-succeeding", null);
        awaitStatus(done, JobStatus.SUCCEEDED);

        // WHEN / THEN
        assertThat(queue.cancel(queued)).as("queued").isTrue();
        assertThat(queue.find(queued).orElseThrow().status()).isEqualTo(JobStatus.CANCELLED);
        assertThat(queue.find(queued).orElseThrow().finishedAt()).isNotNull();
        assertThat(queue.cancel(done)).as("succeeded").isFalse();
        assertThat(queue.cancel(UUID.randomUUID())).as("unknown").isFalse();
        assertThat(queue.find(UUID.randomUUID())).isEmpty();
    }

    @Test
    void shouldDeleteFinishedJobsAfterTheRetention() {
        // GIVEN
        final UUID old = insertFinished("succeeded", "now() - interval '31 days'");
        final UUID oldFailure = insertFinished("failed", "now() - interval '31 days'");
        final UUID recent = insertFinished("succeeded", "now() - interval '29 days'");
        final UUID waiting = queue.enqueue(JobRequest.of("test-succeeding", null)
                .withRunAt(Instant.now().plusSeconds(3600)));
        jdbc.update("UPDATE jobs SET created_at = now() - interval '60 days' WHERE id = ?", waiting);

        // WHEN
        final int deleted = cleanup.deleteFinished();

        // THEN
        assertThat(deleted).isGreaterThanOrEqualTo(2);
        assertThat(queue.find(old)).as("old success").isEmpty();
        assertThat(queue.find(oldFailure)).as("old failure").isEmpty();
        assertThat(queue.find(recent)).as("recent").isPresent();
        assertThat(queue.find(waiting)).as("still queued").isPresent();
    }

    private UUID insert(final String type, final String status, final int attempts, final int maxAttempts,
            final String lockedBy, final String lockedUntil) {
        final UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO jobs (id, type, status, attempts, max_attempts, locked_by, locked_until, started_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, " + lockedUntil + ", now())",
                id, type, status, attempts, maxAttempts, lockedBy);
        return id;
    }

    private UUID insertFinished(final String status, final String finishedAt) {
        final UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO jobs (id, type, status, attempts, max_attempts, finished_at) "
                + "VALUES (?, 'test-nobody', ?, 1, 3, " + finishedAt + ")", id, status);
        return id;
    }

    private JobStatus status(final UUID id) {
        return queue.find(id).orElseThrow().status();
    }

    private void awaitStatus(final UUID id, final JobStatus expected) {
        await(() -> status(id) == expected, "job " + id + " " + expected);
    }

    private static void await(final BooleanSupplier condition, final String description) {
        final long deadline = System.nanoTime() + WAIT.toNanos();
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("Timed out waiting until " + description);
            }
            try {
                Thread.sleep(25);
            } catch (final InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new AssertionError(exception);
            }
        }
    }

    /** What the test handlers did, per job. */
    static final class Handlers {

        final Map<UUID, AtomicInteger> runs = new ConcurrentHashMap<>();

        final Map<UUID, String> payloads = new ConcurrentHashMap<>();

        int record(final Job job) {
            return runs.computeIfAbsent(job.id(), id -> new AtomicInteger()).incrementAndGet();
        }

        int count(final UUID id) {
            final AtomicInteger count = runs.get(id);
            return count == null ? 0 : count.get();
        }
    }

    @TestConfiguration
    static class TestHandlers {

        @Bean
        Handlers runs() {
            return new Handlers();
        }

        @Bean
        JobHandler succeeding(final Handlers runs) {
            return handler("test-succeeding", job -> {
                runs.record(job);
                runs.payloads.put(job.id(), job.payload().toString());
            });
        }

        @Bean
        JobHandler flaky(final Handlers runs) {
            return handler("test-flaky", job -> {
                runs.record(job);
                if (job.attempt() < 3) {
                    throw new IllegalStateException("secret detail of attempt " + job.attempt());
                }
            });
        }

        @Bean
        JobHandler failing(final Handlers runs) {
            return handler("test-failing", job -> {
                runs.record(job);
                throw new IllegalStateException("secret detail");
            });
        }

        @Bean
        JobHandler slow(final Handlers runs) {
            return handler("test-slow", job -> {
                runs.record(job);
                Thread.sleep(3500);
            });
        }

        @Bean
        JobHandler counting(final Handlers runs) {
            return handler("test-counting", job -> {
                runs.record(job);
                Thread.sleep(20);
            });
        }

        private static JobHandler handler(final String type, final Body body) {
            return new JobHandler() {
                @Override
                public String type() {
                    return type;
                }

                @Override
                public void handle(final Job job) throws Exception {
                    body.run(job);
                }
            };
        }

        @FunctionalInterface
        interface Body {
            void run(Job job) throws Exception;
        }
    }
}
