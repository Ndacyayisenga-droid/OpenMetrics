package com.openmetrics.admin;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;
import java.time.Duration;
import java.util.Objects;

/**
 * In-memory rate limits of staff members on the Admin API (docs/ARCHITECTURE.md section 10.1, "per staff user"), in
 * fixed windows of a minute that start with a staff member's first request; refused requests count too. The limits
 * are per process. Only authenticated staff are counted, so the entries are bounded by the staff who exist.
 */
final class StaffRateLimiter {

    /** The length of a window. */
    static final Duration WINDOW = Duration.ofMinutes(1);

    /** At most this many staff members are tracked; far more than exist. */
    private static final long MAX_ENTRIES = 10_000;

    /**
     * The answer for one request.
     *
     * @param allowed whether the request is within the limit
     * @param retryAfterSeconds when the window ends, in whole seconds, at least 1
     */
    record Decision(boolean allowed, long retryAfterSeconds) {
    }

    /** A window's start (ticker nanoseconds) and the requests counted in it. */
    private record Window(long start, int count) {
    }

    private final Cache<String, Window> windows;

    private final Ticker ticker;

    private final int perMinute;

    /**
     * Creates a rate limiter.
     *
     * @param perMinute the requests one staff member may send in a window
     * @param ticker the clock of the windows
     */
    StaffRateLimiter(final int perMinute, final Ticker ticker) {
        if (perMinute < 1) {
            throw new IllegalArgumentException("perMinute must be at least 1");
        }
        this.perMinute = perMinute;
        this.ticker = Objects.requireNonNull(ticker, "ticker must not be null");
        this.windows = Caffeine.newBuilder().expireAfterWrite(WINDOW).maximumSize(MAX_ENTRIES).ticker(ticker).build();
    }

    /**
     * Counts a request of a staff member.
     *
     * @param subject the staff member's subject at the staff identity provider
     * @return whether the request is within the limit
     */
    Decision hit(final String subject) {
        Objects.requireNonNull(subject, "subject must not be null");
        final long now = ticker.read();
        final long windowNanos = WINDOW.toNanos();
        final Window window = windows.asMap().compute(subject, (ignored, current) ->
                current == null || now - current.start() >= windowNanos
                        ? new Window(now, 1)
                        : new Window(current.start(), current.count() == Integer.MAX_VALUE
                                ? current.count() : current.count() + 1));
        final long nanosLeft = Math.max(0, window.start() + windowNanos - now);
        return new Decision(window.count() <= perMinute, Math.max(1, (nanosLeft + 999_999_999L) / 1_000_000_000L));
    }
}
