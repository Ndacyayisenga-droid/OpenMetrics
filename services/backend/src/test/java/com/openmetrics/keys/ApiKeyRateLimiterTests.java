package com.openmetrics.keys;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class ApiKeyRateLimiterTests {

    private final AtomicLong nanos = new AtomicLong();

    private final ApiKeyRateLimiter limiter =
            new ApiKeyRateLimiter(new KeysProperties(Duration.ofMinutes(1), 3, 100, 4), nanos::get);

    @Test
    void shouldAllowTheLimitPerWindowAndThenRefuse() {
        // GIVEN
        final UUID key = UUID.randomUUID();

        // WHEN
        final ApiKeyRateLimiter.Decision first = limiter.hit(key);
        limiter.hit(key);
        final ApiKeyRateLimiter.Decision third = limiter.hit(key);
        nanos.addAndGet(Duration.ofSeconds(20).toNanos());
        final ApiKeyRateLimiter.Decision fourth = limiter.hit(key);

        // THEN
        assertThat(first).as("first request")
                .isEqualTo(new ApiKeyRateLimiter.Decision(true, new AuthenticatedApiKey.RateLimit(3, 2, 60)));
        assertThat(third).as("third request")
                .isEqualTo(new ApiKeyRateLimiter.Decision(true, new AuthenticatedApiKey.RateLimit(3, 0, 60)));
        assertThat(fourth).as("fourth request")
                .isEqualTo(new ApiKeyRateLimiter.Decision(false, new AuthenticatedApiKey.RateLimit(3, 0, 40)));
    }

    @Test
    void shouldStartAgainWhenTheWindowEnds() {
        // GIVEN
        final UUID key = UUID.randomUUID();
        for (int i = 0; i < 4; i++) {
            limiter.hit(key);
        }

        // WHEN
        nanos.addAndGet(Duration.ofMinutes(1).toNanos());
        final ApiKeyRateLimiter.Decision decision = limiter.hit(key);

        // THEN
        assertThat(decision.allowed()).as("allowed in the next window").isTrue();
        assertThat(decision.rateLimit().remaining()).as("remaining").isEqualTo(2);
    }

    @Test
    void shouldCountEachKeyOnItsOwn() {
        // GIVEN
        final UUID key = UUID.randomUUID();
        for (int i = 0; i < 4; i++) {
            limiter.hit(key);
        }

        // WHEN / THEN
        assertThat(limiter.hit(UUID.randomUUID()).allowed()).as("another key").isTrue();
    }
}
