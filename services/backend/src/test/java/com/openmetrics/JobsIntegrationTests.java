package com.openmetrics;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import net.javacrumbs.shedlock.core.LockConfiguration;
import net.javacrumbs.shedlock.provider.jdbctemplate.JdbcTemplateLockProvider;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * {@link Jobs} across instances (ADR 012): two instances, each with its own lock provider, share the lock table in
 * PostgreSQL. Every test uses its own job name.
 */
@SpringBootTest
class JobsIntegrationTests extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    private Jobs instance() {
        return new Jobs(jdbc, new SimpleMeterRegistry());
    }

    @Test
    void shouldNeverRunTheSameTaskOnTwoInstancesAtOnce() throws Exception {
        // GIVEN: the first instance is in the middle of a run
        final Jobs first = instance();
        final Jobs second = instance();
        final CountDownLatch running = new CountDownLatch(1);
        final CountDownLatch finish = new CountDownLatch(1);
        final AtomicInteger runs = new AtomicInteger();
        final CompletableFuture<Boolean> firstRun = CompletableFuture.supplyAsync(() -> first.run("two-instances",
                Duration.ofMinutes(1), () -> {
                    runs.incrementAndGet();
                    running.countDown();
                    await(finish);
                }));
        assertThat(running.await(10, TimeUnit.SECONDS)).as("first run started").isTrue();

        // WHEN
        final boolean secondWhileRunning = second.run("two-instances", Duration.ofMinutes(1), runs::incrementAndGet);
        finish.countDown();
        final boolean firstResult = firstRun.get(10, TimeUnit.SECONDS);
        final boolean secondAfterwards = second.run("two-instances", Duration.ofMinutes(1), runs::incrementAndGet);

        // THEN
        assertThat(firstResult).as("first instance ran").isTrue();
        assertThat(secondWhileRunning).as("second instance while the first runs").isFalse();
        assertThat(secondAfterwards).as("second instance after the first finished").isTrue();
        assertThat(runs).hasValue(2);
    }

    @Test
    void shouldRunAgainOnceTheLockOfACrashedInstanceExpires() throws Exception {
        // GIVEN: an instance took the lock for at most one second and never released it
        new JdbcTemplateLockProvider(JdbcTemplateLockProvider.Configuration.builder().withJdbcTemplate(jdbc)
                .usingDbTime().build())
                .lock(new LockConfiguration(Instant.now(), "crashed", Duration.ofSeconds(1), Duration.ZERO));
        final Jobs other = instance();

        // WHEN / THEN
        assertThat(other.run("crashed", Duration.ofMinutes(1), () -> { })).as("while locked").isFalse();
        Thread.sleep(1500);
        assertThat(other.run("crashed", Duration.ofMinutes(1), () -> { })).as("after the lock expired").isTrue();
    }

    @Test
    void shouldKeepTheLockInPostgreSql() {
        // WHEN
        instance().run("in-postgres", Duration.ofMinutes(1), () -> { });

        // THEN: released, so lock_until is no later than now
        assertThat(jdbc.queryForObject("SELECT lock_until <= now() FROM shedlock WHERE name = 'in-postgres'",
                Boolean.class)).isTrue();
    }

    private static void await(final CountDownLatch latch) {
        try {
            latch.await(10, TimeUnit.SECONDS);
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }
}
