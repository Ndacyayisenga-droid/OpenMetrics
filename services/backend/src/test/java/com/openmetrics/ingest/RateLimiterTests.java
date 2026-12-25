package com.openmetrics.ingest;

import static org.assertj.core.api.Assertions.assertThat;

import com.github.benmanes.caffeine.cache.Ticker;
import java.net.InetAddress;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

/** {@link RateLimiter}: fixed windows per client and per key, with a clock the test moves forward. */
class RateLimiterTests {

    private static final InetAddress CLIENT = InetAddress.ofLiteral("203.0.113.9");

    private static final String KEY = "om_pk_0123456789abcdef";

    private final AtomicLong nanos = new AtomicLong(1_000_000_000L);

    private final RateLimiter limiter = new RateLimiter(TestIngestProperties.of("rate-limit-window", "10s",
            "rate-limit-per-client", "3", "rate-limit-per-key", "5"), (Ticker) nanos::get, new SecureRandom());

    private void advance(final Duration duration) {
        nanos.addAndGet(duration.toNanos());
    }

    @Test
    void shouldAllowAClientUpToItsLimitAndCountDown() {
        // WHEN
        final RateLimiter.Decision first = limiter.client(CLIENT);
        limiter.client(CLIENT);
        final RateLimiter.Decision third = limiter.client(CLIENT);
        final RateLimiter.Decision fourth = limiter.client(CLIENT);

        // THEN
        assertThat(first).as("first").isEqualTo(new RateLimiter.Decision(true, 3, 2, 10));
        assertThat(third).as("third").isEqualTo(new RateLimiter.Decision(true, 3, 0, 10));
        assertThat(fourth).as("fourth").isEqualTo(new RateLimiter.Decision(false, 3, 0, 10));
    }

    @Test
    void shouldCountDownTheSecondsUntilTheWindowEnds() {
        // GIVEN
        limiter.client(CLIENT);

        // WHEN
        advance(Duration.ofMillis(6_500));
        final RateLimiter.Decision later = limiter.client(CLIENT);
        advance(Duration.ofMillis(3_400));
        final RateLimiter.Decision last = limiter.client(CLIENT);

        // THEN: rounded up, never 0
        assertThat(later.resetSeconds()).as("3.5 seconds left").isEqualTo(4);
        assertThat(last.resetSeconds()).as("0.1 seconds left").isEqualTo(1);
    }

    @Test
    void shouldStartAgainInTheNextWindow() {
        // GIVEN: the client is over its limit
        for (int i = 0; i < 5; i++) {
            limiter.client(CLIENT);
        }

        // WHEN
        advance(Duration.ofSeconds(10));
        final RateLimiter.Decision next = limiter.client(CLIENT);

        // THEN
        assertThat(next).isEqualTo(new RateLimiter.Decision(true, 3, 2, 10));
    }

    @Test
    void shouldStartAgainInTheNextWindowEvenIfTheClientNeverStopped() {
        // GIVEN: over the limit, and still sending in the middle of the window
        for (int i = 0; i < 5; i++) {
            limiter.client(CLIENT);
        }
        advance(Duration.ofSeconds(6));
        final RateLimiter.Decision during = limiter.client(CLIENT);

        // WHEN: 11 seconds after the window started
        advance(Duration.ofSeconds(5));
        final RateLimiter.Decision next = limiter.client(CLIENT);

        // THEN
        assertThat(during.allowed()).as("during the window").isFalse();
        assertThat(next).as("in the next window").isEqualTo(new RateLimiter.Decision(true, 3, 2, 10));
    }

    @Test
    void shouldCountClientsSeparately() {
        // GIVEN
        for (int i = 0; i < 3; i++) {
            limiter.client(CLIENT);
        }

        // WHEN
        final RateLimiter.Decision other = limiter.client(InetAddress.ofLiteral("203.0.113.10"));

        // THEN
        assertThat(other.allowed()).as("another client").isTrue();
        assertThat(limiter.client(CLIENT).allowed()).as("the first client").isFalse();
    }

    @Test
    void shouldCountAnIpv6NetworkAsOneClient() {
        // GIVEN: three requests from addresses of one /64
        limiter.client(InetAddress.ofLiteral("2001:db8:1:2::1"));
        limiter.client(InetAddress.ofLiteral("2001:db8:1:2::2"));
        limiter.client(InetAddress.ofLiteral("2001:db8:1:2:ffff:ffff:ffff:ffff"));

        // WHEN
        final RateLimiter.Decision sameNetwork = limiter.client(InetAddress.ofLiteral("2001:db8:1:2::3"));
        final RateLimiter.Decision otherNetwork = limiter.client(InetAddress.ofLiteral("2001:db8:1:3::1"));

        // THEN
        assertThat(sameNetwork.allowed()).as("same /64").isFalse();
        assertThat(otherNetwork.allowed()).as("next /64").isTrue();
    }

    @Test
    void shouldLimitAKeyOverAllClients() {
        // WHEN
        RateLimiter.Decision decision = null;
        for (int i = 0; i < 6; i++) {
            decision = limiter.key(KEY);
        }

        // THEN
        assertThat(decision).isEqualTo(new RateLimiter.Decision(false, 5, 0, 10));
        assertThat(limiter.key("om_pk_fedcba9876543210").allowed()).as("another key").isTrue();
    }

    @Test
    void shouldCountKeysAndClientsSeparately() {
        // GIVEN: the key is over its limit
        for (int i = 0; i < 6; i++) {
            limiter.key(KEY);
        }

        // THEN
        assertThat(limiter.client(CLIENT).allowed()).as("client").isTrue();
    }

    @Test
    void shouldTellWhetherAClientIsExhaustedWithoutCountingIt() {
        // GIVEN
        assertThat(limiter.clientExhausted(CLIENT)).as("unknown client").isFalse();
        limiter.client(CLIENT);
        limiter.client(CLIENT);

        // WHEN
        final boolean twoOfThree = limiter.clientExhausted(CLIENT);
        final boolean peekedAgain = limiter.clientExhausted(CLIENT);
        final RateLimiter.Decision third = limiter.client(CLIENT);

        // THEN
        assertThat(twoOfThree).as("two of three").isFalse();
        assertThat(peekedAgain).as("peeking does not count").isFalse();
        assertThat(third.allowed()).as("third request").isTrue();
        assertThat(limiter.clientExhausted(CLIENT)).as("three of three").isTrue();
        assertThat(limiter.clientExhausted(InetAddress.ofLiteral("203.0.113.10"))).as("another client").isFalse();
        advance(Duration.ofSeconds(10));
        assertThat(limiter.clientExhausted(CLIENT)).as("next window").isFalse();
    }
}
