package com.openmetrics.stats;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;
import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * In-memory limits of shared links (feature A19), in fixed windows of {@link SharingProperties#window()} per link:
 * reads of the numbers, and password checks. A window starts with a link's first request; every request in it counts,
 * refused ones too. Only links that exist are counted, so the counts kept are bounded by the links. Per process.
 */
@Component
@OnlyInRoles(Role.APP)
class SharedLinkRateLimiter {

    /** What is counted. */
    enum Kind { VIEW, PASSWORD }

    private record Key(UUID linkId, Kind kind) {
    }

    /** A window's start (ticker nanoseconds) and the requests counted in it. */
    private record Window(long start, int count) {
    }

    private final Cache<Key, Window> windows;

    private final Ticker ticker;

    private final long windowNanos;

    private final int views;

    private final int passwords;

    @Autowired
    SharedLinkRateLimiter(final SharingProperties properties) {
        this(properties, Ticker.systemTicker());
    }

    /**
     * Creates a rate limiter.
     *
     * @param properties the window and the limits
     * @param ticker the clock of the windows
     */
    SharedLinkRateLimiter(final SharingProperties properties, final Ticker ticker) {
        Objects.requireNonNull(properties, "properties must not be null");
        this.ticker = Objects.requireNonNull(ticker, "ticker must not be null");
        this.windowNanos = properties.window().toNanos();
        this.views = properties.viewsPerWindow();
        this.passwords = properties.passwordAttempts();
        this.windows = Caffeine.newBuilder()
                .expireAfterWrite(properties.window())
                .maximumSize(properties.maxEntries())
                .ticker(ticker)
                .build();
    }

    /**
     * Counts a request of a link.
     *
     * @param linkId a link that exists
     * @param kind what the request does
     * @throws SharedLinkRateLimitedException if the link is over its limit for this kind
     */
    void hit(final UUID linkId, final Kind kind) {
        Objects.requireNonNull(linkId, "linkId must not be null");
        Objects.requireNonNull(kind, "kind must not be null");
        final long now = ticker.read();
        final Window window = windows.asMap().compute(new Key(linkId, kind), (ignored, current) ->
                current == null || now - current.start() >= windowNanos
                        ? new Window(now, 1)
                        : new Window(current.start(), current.count() == Integer.MAX_VALUE
                                ? current.count() : current.count() + 1));
        final int limit = kind == Kind.VIEW ? views : passwords;
        if (window.count() > limit) {
            final long nanosLeft = Math.max(0, window.start() + windowNanos - now);
            throw new SharedLinkRateLimitedException(kind == Kind.VIEW
                    ? "This link was opened too often. Try again in a few minutes."
                    : "Too many password attempts for this link. Try again in a few minutes.",
                    Math.max(1, (nanosLeft + 999_999_999L) / 1_000_000_000L));
        }
    }
}
