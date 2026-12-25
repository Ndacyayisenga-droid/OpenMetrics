package com.openmetrics.keys;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * In-memory rate limits of secret API keys, in fixed windows of {@link KeysProperties#rateLimitWindow()}. A window
 * starts with the first request of a key; every request in it counts, refused ones too. Only keys that work are
 * counted, so the keys tracked are bounded by the keys that exist. The limits are per process.
 */
@Component
class ApiKeyRateLimiter {

    /**
     * The answer for one request.
     *
     * @param allowed whether the request is within the limit
     * @param rateLimit the key's limit after the request
     */
    record Decision(boolean allowed, AuthenticatedApiKey.RateLimit rateLimit) {
    }

    /** A window's start (ticker nanoseconds) and the requests counted in it. */
    private record Window(long start, int count) {
    }

    private final Cache<UUID, Window> windows;

    private final Ticker ticker;

    private final long windowNanos;

    private final int perKey;

    @Autowired
    ApiKeyRateLimiter(final KeysProperties properties) {
        this(properties, Ticker.systemTicker());
    }

    /**
     * Creates a rate limiter.
     *
     * @param properties the window and the limit
     * @param ticker the clock of the windows
     */
    ApiKeyRateLimiter(final KeysProperties properties, final Ticker ticker) {
        Objects.requireNonNull(properties, "properties must not be null");
        this.ticker = Objects.requireNonNull(ticker, "ticker must not be null");
        this.windowNanos = properties.rateLimitWindow().toNanos();
        this.perKey = properties.rateLimitPerKey();
        this.windows = Caffeine.newBuilder()
                .expireAfterWrite(properties.rateLimitWindow())
                .maximumSize(properties.rateLimitMaxEntries())
                .ticker(ticker)
                .build();
    }

    /**
     * Counts a request with a key.
     *
     * @param keyId a key that works
     * @return whether the key is within its limit
     */
    Decision hit(final UUID keyId) {
        Objects.requireNonNull(keyId, "keyId must not be null");
        final long now = ticker.read();
        final Window window = windows.asMap().compute(keyId, (ignored, current) ->
                current == null || now - current.start() >= windowNanos
                        ? new Window(now, 1)
                        : new Window(current.start(), current.count() == Integer.MAX_VALUE
                                ? current.count() : current.count() + 1));
        final long nanosLeft = Math.max(0, window.start() + windowNanos - now);
        final long resetSeconds = Math.max(1, (nanosLeft + 999_999_999L) / 1_000_000_000L);
        return new Decision(window.count() <= perKey,
                new AuthenticatedApiKey.RateLimit(perKey, Math.max(0, perKey - window.count()), resetSeconds));
    }
}
