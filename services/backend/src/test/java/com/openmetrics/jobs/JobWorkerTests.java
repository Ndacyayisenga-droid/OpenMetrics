package com.openmetrics.jobs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class JobWorkerTests {

    private static final JobsProperties PROPERTIES = new JobsProperties(Duration.ofSeconds(1), 4,
            Duration.ofMinutes(5), Duration.ofSeconds(30), Duration.ofHours(1), 5, Duration.ofDays(30));

    @Nested
    class RetryDelay {

        private final JobWorker worker = worker(List.of());

        @Test
        void shouldDoubleTheDelayWithEveryAttempt() {
            assertThat(worker.retryDelay(1, 0.999999)).as("first retry").isBetween(
                    Duration.ofMillis(29_999), Duration.ofSeconds(30));
            assertThat(worker.retryDelay(2, 0.999999)).as("second").isBetween(
                    Duration.ofMillis(59_999), Duration.ofSeconds(60));
            assertThat(worker.retryDelay(3, 0.999999)).as("third").isBetween(
                    Duration.ofMillis(119_999), Duration.ofSeconds(120));
        }

        @Test
        void shouldApplyJitterBetweenHalfAndAllOfTheDelay() {
            assertThat(worker.retryDelay(1, 0)).isEqualTo(Duration.ofSeconds(15));
            assertThat(worker.retryDelay(1, 0.5)).isEqualTo(Duration.ofMillis(22_500));
        }

        @Test
        void shouldCapTheDelay() {
            assertThat(worker.retryDelay(8, 0.999999)).as("30 s × 128 is above an hour")
                    .isBetween(Duration.ofMillis(3_599_990), Duration.ofHours(1));
            assertThat(worker.retryDelay(100, 0.999999)).as("no overflow")
                    .isBetween(Duration.ofMillis(3_599_990), Duration.ofHours(1));
            assertThat(worker.retryDelay(Integer.MAX_VALUE, 0)).isEqualTo(Duration.ofMinutes(30));
        }
    }

    @Nested
    class Handlers {

        @Test
        void shouldRefuseTwoHandlersOfOneType() {
            assertThatIllegalStateException()
                    .isThrownBy(() -> JobWorker.byType(List.of(handler("export"), handler("export"))))
                    .withMessageContaining("export");
        }

        @Test
        void shouldRefuseAnInvalidType() {
            assertThatIllegalArgumentException().isThrownBy(() -> JobWorker.byType(List.of(handler("Export"))));
            assertThatIllegalArgumentException().isThrownBy(() -> JobWorker.byType(List.of(handler("1-export"))));
            assertThatIllegalArgumentException().isThrownBy(() -> JobWorker.byType(List.of(handler("a,b"))));
        }

        @Test
        void shouldMapHandlersByType() {
            final JobHandler export = handler("export");
            final JobHandler deletion = handler("granular-deletion");

            assertThat(JobWorker.byType(List.of(export, deletion)))
                    .containsEntry("export", export)
                    .containsEntry("granular-deletion", deletion)
                    .hasSize(2);
        }
    }

    private static JobWorker worker(final List<JobHandler> handlers) {
        return new JobWorker(new org.springframework.jdbc.core.JdbcTemplate(), JsonMapper.builder().build(),
                PROPERTIES, new SimpleMeterRegistry(), handlers);
    }

    private static JobHandler handler(final String type) {
        return new JobHandler() {
            @Override
            public String type() {
                return type;
            }

            @Override
            public void handle(final Job job) {
                // Nothing to do.
            }
        };
    }
}
