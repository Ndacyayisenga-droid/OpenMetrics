package com.openmetrics.stats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class SharedLinkRateLimiterTests {

    private final AtomicLong nanos = new AtomicLong();

    private final SharedLinkRateLimiter limiter = new SharedLinkRateLimiter(
            new SharingProperties(3, 2, Duration.ofMinutes(10), Duration.ofHours(12), 100), nanos::get);

    @Test
    void shouldAllowTheViewsOfAWindowAndThenRefuseWithTheSecondsLeft() {
        // GIVEN
        final UUID link = UUID.randomUUID();
        for (int i = 0; i < 3; i++) {
            limiter.hit(link, SharedLinkRateLimiter.Kind.VIEW);
        }
        nanos.addAndGet(Duration.ofMinutes(4).toNanos());

        // WHEN / THEN
        assertThatThrownBy(() -> limiter.hit(link, SharedLinkRateLimiter.Kind.VIEW))
                .isInstanceOfSatisfying(SharedLinkRateLimitedException.class,
                        exception -> assertThat(exception.retryAfterSeconds()).isEqualTo(360));
    }

    @Test
    void shouldCountPasswordChecksAndViewsAndLinksApart() {
        // GIVEN
        final UUID link = UUID.randomUUID();
        limiter.hit(link, SharedLinkRateLimiter.Kind.PASSWORD);
        limiter.hit(link, SharedLinkRateLimiter.Kind.PASSWORD);

        // WHEN / THEN
        assertThatThrownBy(() -> limiter.hit(link, SharedLinkRateLimiter.Kind.PASSWORD))
                .isInstanceOf(SharedLinkRateLimitedException.class)
                .hasMessageContaining("password");
        assertThatNoException().isThrownBy(() -> limiter.hit(link, SharedLinkRateLimiter.Kind.VIEW));
        assertThatNoException().isThrownBy(() -> limiter.hit(UUID.randomUUID(), SharedLinkRateLimiter.Kind.PASSWORD));
    }

    @Test
    void shouldStartAgainWhenTheWindowEnds() {
        // GIVEN
        final UUID link = UUID.randomUUID();
        for (int i = 0; i < 3; i++) {
            limiter.hit(link, SharedLinkRateLimiter.Kind.VIEW);
        }

        // WHEN
        nanos.addAndGet(Duration.ofMinutes(10).toNanos());

        // THEN
        assertThatNoException().isThrownBy(() -> limiter.hit(link, SharedLinkRateLimiter.Kind.VIEW));
    }
}
