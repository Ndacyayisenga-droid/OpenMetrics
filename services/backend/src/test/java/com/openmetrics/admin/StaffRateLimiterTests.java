package com.openmetrics.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.benmanes.caffeine.cache.Ticker;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

/** The fixed windows of {@link StaffRateLimiter}. */
class StaffRateLimiterTests {

    private final AtomicLong nanos = new AtomicLong(1_000);

    private final Ticker ticker = nanos::get;

    @Test
    void shouldAllowTheLimitAndRefuseTheNextRequest() {
        // GIVEN
        final StaffRateLimiter limiter = new StaffRateLimiter(3, ticker);

        // WHEN
        final boolean first = limiter.hit("ada").allowed();
        final boolean second = limiter.hit("ada").allowed();
        final boolean third = limiter.hit("ada").allowed();
        final StaffRateLimiter.Decision fourth = limiter.hit("ada");

        // THEN
        assertThat(first && second && third).as("within the limit").isTrue();
        assertThat(fourth.allowed()).as("above the limit").isFalse();
        assertThat(fourth.retryAfterSeconds()).as("retry after").isEqualTo(60);
    }

    @Test
    void shouldCountEachStaffMemberOnTheirOwn() {
        // GIVEN
        final StaffRateLimiter limiter = new StaffRateLimiter(1, ticker);
        limiter.hit("ada");

        // WHEN
        final boolean other = limiter.hit("grace").allowed();

        // THEN
        assertThat(other).as("another staff member").isTrue();
        assertThat(limiter.hit("ada").allowed()).as("the first staff member").isFalse();
    }

    @Test
    void shouldStartANewWindowAfterAMinute() {
        // GIVEN
        final StaffRateLimiter limiter = new StaffRateLimiter(1, ticker);
        limiter.hit("ada");
        nanos.addAndGet(Duration.ofSeconds(59).toNanos());
        final StaffRateLimiter.Decision late = limiter.hit("ada");

        // WHEN
        nanos.addAndGet(Duration.ofSeconds(1).toNanos());
        final boolean next = limiter.hit("ada").allowed();

        // THEN
        assertThat(late.allowed()).as("still in the first window").isFalse();
        assertThat(late.retryAfterSeconds()).as("retry after").isEqualTo(1);
        assertThat(next).as("in the next window").isTrue();
    }

    @Test
    void shouldRoundTheRetryUpToWholeSeconds() {
        // GIVEN
        final StaffRateLimiter limiter = new StaffRateLimiter(1, ticker);
        limiter.hit("ada");
        nanos.addAndGet(Duration.ofMillis(30_500).toNanos());

        // WHEN
        final StaffRateLimiter.Decision decision = limiter.hit("ada");

        // THEN
        assertThat(decision.retryAfterSeconds()).as("retry after").isEqualTo(30);
    }

    @Test
    void shouldRefuseALimitBelowOne() {
        assertThatThrownBy(() -> new StaffRateLimiter(0, ticker)).isInstanceOf(IllegalArgumentException.class);
    }
}
