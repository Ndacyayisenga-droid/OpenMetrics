package com.openmetrics.jobs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class JobRequestTests {

    @Test
    void shouldAcceptAValidRequest() {
        final Instant later = Instant.parse("2026-12-28T00:00:00Z");

        final JobRequest request = JobRequest.of("export", "payload").withKey("k").withRunAt(later).withMaxAttempts(7);

        assertThat(request.type()).isEqualTo("export");
        assertThat(request.payload()).isEqualTo("payload");
        assertThat(request.key()).isEqualTo("k");
        assertThat(request.runAt()).isEqualTo(later);
        assertThat(request.maxAttempts()).isEqualTo(7);
    }

    @Test
    void shouldRefuseInvalidTypes() {
        assertThatNullPointerException().isThrownBy(() -> JobRequest.of(null, null));
        assertThatIllegalArgumentException().isThrownBy(() -> JobRequest.of("", null));
        assertThatIllegalArgumentException().isThrownBy(() -> JobRequest.of("Export", null));
        assertThatIllegalArgumentException().isThrownBy(() -> JobRequest.of("export_csv", null));
        assertThatIllegalArgumentException().isThrownBy(() -> JobRequest.of("a".repeat(64), null));
        assertThat(JobRequest.of("a".repeat(63), null).type()).hasSize(63);
    }

    @Test
    void shouldRefuseInvalidKeysAndAttempts() {
        final JobRequest request = JobRequest.of("export", null);

        assertThatIllegalArgumentException().isThrownBy(() -> request.withKey(""));
        assertThatIllegalArgumentException().isThrownBy(() -> request.withKey("k".repeat(201)));
        assertThatIllegalArgumentException().isThrownBy(() -> request.withMaxAttempts(0));
        assertThatIllegalArgumentException().isThrownBy(() -> request.withMaxAttempts(101));
        assertThat(request.withKey("k".repeat(200)).key()).hasSize(200);
    }

    @Test
    void shouldValidateTheSettings() {
        final Duration second = Duration.ofSeconds(1);

        assertThatIllegalArgumentException().isThrownBy(() ->
                new JobsProperties(Duration.ZERO, 4, second, second, second, 5, second));
        assertThatIllegalArgumentException().isThrownBy(() ->
                new JobsProperties(second, 0, second, second, second, 5, second));
        assertThatIllegalArgumentException().isThrownBy(() ->
                new JobsProperties(second, 4, Duration.ofMillis(999), second, second, 5, second));
        assertThatIllegalArgumentException().isThrownBy(() ->
                new JobsProperties(second, 4, second, Duration.ofSeconds(2), second, 5, second));
        assertThatIllegalArgumentException().isThrownBy(() ->
                new JobsProperties(second, 4, second, second, second, 101, second));
    }
}
