package com.openmetrics;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.javacrumbs.shedlock.core.LockConfiguration;
import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.core.SimpleLock;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * {@link Jobs} with a lock held in memory: locking, outcome, metric and log. Across instances: JobsIntegrationTests.
 */
@ExtendWith(OutputCaptureExtension.class)
class JobsTests {

    /** One lock per name, like the table, and a record of what was asked. */
    private static final class Locks implements LockProvider {

        private final List<String> held = new ArrayList<>();

        private final List<LockConfiguration> requested = new ArrayList<>();

        private boolean failing;

        @Override
        public Optional<SimpleLock> lock(final LockConfiguration configuration) {
            requested.add(configuration);
            if (failing) {
                throw new IllegalStateException("database down");
            }
            if (held.contains(configuration.getName())) {
                return Optional.empty();
            }
            held.add(configuration.getName());
            return Optional.of(() -> held.remove(configuration.getName()));
        }
    }

    private final Locks locks = new Locks();

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();

    private final Jobs jobs = new Jobs(locks, meters, Clock.systemUTC());

    private long runs(final String job, final String outcome) {
        return meters.get(Jobs.METRIC).tag("job", job).tag("outcome", outcome).timer().count();
    }

    @Test
    void shouldRunTheTaskUnderItsLockAndReleaseIt(final CapturedOutput output) {
        // GIVEN
        final List<Boolean> lockedWhileRunning = new ArrayList<>();

        // WHEN
        final boolean ran = jobs.run("cleanup", Duration.ofMinutes(5),
                () -> lockedWhileRunning.add(locks.held.contains("cleanup")));

        // THEN
        assertThat(ran).as("ran").isTrue();
        assertThat(lockedWhileRunning).as("locked while running").containsExactly(true);
        assertThat(locks.held).as("released").isEmpty();
        assertThat(locks.requested.getFirst().getLockAtMostFor()).isEqualTo(Duration.ofMinutes(5));
        assertThat(runs("cleanup", "success")).as("timed").isEqualTo(1);
        assertThat(output).containsPattern("Job cleanup run [0-9a-f]{8} finished: success in \\d+ ms");
    }

    @Test
    void shouldSkipATaskThatAnotherInstanceRuns() {
        // GIVEN
        locks.held.add("cleanup");
        final List<String> ran = new ArrayList<>();

        // WHEN
        final boolean result = jobs.run("cleanup", Duration.ofMinutes(5), () -> ran.add("cleanup"));

        // THEN
        assertThat(result).isFalse();
        assertThat(ran).isEmpty();
        assertThat(meters.find(Jobs.METRIC).timers()).as("no run timed").isEmpty();
    }

    @Test
    void shouldReportAFailureReleaseTheLockAndRunAgainNextTime(final CapturedOutput output) {
        // WHEN
        final boolean failed = jobs.run("cleanup", Duration.ofMinutes(5), () -> {
            throw new IllegalStateException("boom");
        });
        final boolean again = jobs.run("cleanup", Duration.ofMinutes(5), () -> { });

        // THEN
        assertThat(failed).as("the failed run ran").isTrue();
        assertThat(again).as("the next run").isTrue();
        assertThat(runs("cleanup", "failure")).isEqualTo(1);
        assertThat(runs("cleanup", "success")).isEqualTo(1);
        assertThat(output).contains("ERROR").containsPattern("Job cleanup run [0-9a-f]{8} failed")
                .contains("java.lang.IllegalStateException: boom");
    }

    @Test
    void shouldSkipTheRunWhenTheLockCannotBeTaken() {
        // GIVEN
        locks.failing = true;
        final List<String> ran = new ArrayList<>();

        // WHEN / THEN
        assertThat(jobs.run("cleanup", Duration.ofMinutes(5), () -> ran.add("cleanup"))).isFalse();
        assertThat(ran).isEmpty();
    }
}
