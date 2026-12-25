package com.openmetrics.ingest;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.Objects;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * In-memory rate limits of the tracking endpoint (docs/ARCHITECTURE.md, section 7.7): per client address and per
 * tracking key, in fixed windows of {@link IngestProperties#rateLimitWindow()}. A window starts with the first
 * request of a client or key; every request in it counts, refused ones too.
 *
 * <p>Client addresses are held only as a keyed hash (HMAC-SHA-256) with a secret that is created at startup and
 * never leaves the process, so the limiter's memory holds no IP address (section 15.2). An IPv6 address counts by
 * its /64 network, which a single device or household usually has to itself. The limits are per process: with
 * several ingest instances, each counts on its own.
 */
@Component
class RateLimiter {

    /**
     * The answer for one request.
     *
     * @param allowed whether the request is within the limit
     * @param limit requests allowed per window
     * @param remaining requests left in the current window
     * @param resetSeconds whole seconds until the window ends, at least 1
     */
    record Decision(boolean allowed, int limit, int remaining, long resetSeconds) {
    }

    /** A window's start (ticker nanoseconds) and the requests counted in it. */
    private record Window(long start, int count) {
    }

    private static final String HMAC = "HmacSHA256";

    private final Cache<String, Window> windows;

    private final Ticker ticker;

    private final long windowNanos;

    private final int perClient;

    private final int perKey;

    private final SecretKeySpec secret;

    @Autowired
    RateLimiter(final IngestProperties properties) {
        this(properties, Ticker.systemTicker(), new SecureRandom());
    }

    /**
     * Creates a rate limiter.
     *
     * @param properties the window and the limits
     * @param ticker the clock of the windows
     * @param random the source of the hashing secret; a secure one, since the secret keeps addresses unguessable
     */
    RateLimiter(final IngestProperties properties, final Ticker ticker, final SecureRandom random) {
        Objects.requireNonNull(properties, "properties must not be null");
        this.ticker = Objects.requireNonNull(ticker, "ticker must not be null");
        this.windowNanos = properties.rateLimitWindow().toNanos();
        this.perClient = properties.rateLimitPerClient();
        this.perKey = properties.rateLimitPerKey();
        this.windows = Caffeine.newBuilder()
                .expireAfterWrite(properties.rateLimitWindow())
                .maximumSize(properties.rateLimitMaxEntries())
                .ticker(ticker)
                .build();
        final byte[] key = new byte[32];
        Objects.requireNonNull(random, "random must not be null").nextBytes(key);
        this.secret = new SecretKeySpec(key, HMAC);
    }

    /**
     * Counts a request from a client.
     *
     * @param address the client address
     * @return whether the client is within its limit
     */
    Decision client(final InetAddress address) {
        Objects.requireNonNull(address, "address must not be null");
        return hit("c:" + hash(address), perClient);
    }

    /**
     * Counts a request with a tracking key.
     *
     * @param key a tracking key that works (so the keys counted are bounded by the keys that exist)
     * @return whether the key is within its limit
     */
    Decision key(final String key) {
        Objects.requireNonNull(key, "key must not be null");
        return hit("k:" + key, perKey);
    }

    /**
     * Whether a client has used up its limit in the current window, without counting a request. Used before work
     * that is counted only when it fails, such as checking a secret API key.
     *
     * @param address the client address
     * @return {@code true} if the client's next request would be refused
     */
    boolean clientExhausted(final InetAddress address) {
        Objects.requireNonNull(address, "address must not be null");
        final long now = ticker.read();
        final @Nullable Window window = windows.getIfPresent("c:" + hash(address));
        return window != null && now - window.start() < windowNanos && window.count() >= perClient;
    }

    private Decision hit(final String id, final int limit) {
        final long now = ticker.read();
        final Window window = windows.asMap().compute(id, (ignored, current) ->
                current == null || now - current.start() >= windowNanos
                        ? new Window(now, 1)
                        : new Window(current.start(), current.count() == Integer.MAX_VALUE
                                ? current.count() : current.count() + 1));
        final long nanosLeft = Math.max(0, window.start() + windowNanos - now);
        final long resetSeconds = Math.max(1, (nanosLeft + 999_999_999L) / 1_000_000_000L);
        return new Decision(window.count() <= limit, limit, Math.max(0, limit - window.count()), resetSeconds);
    }

    private String hash(final InetAddress address) {
        final byte[] bytes = address instanceof Inet6Address ? Arrays.copyOf(address.getAddress(), 8)
                : address.getAddress();
        try {
            final Mac mac = Mac.getInstance(HMAC);
            mac.init(secret);
            return Base64.getUrlEncoder().withoutPadding().encodeToString(Arrays.copyOf(mac.doFinal(bytes), 16));
        } catch (final GeneralSecurityException exception) {
            throw new IllegalStateException("HMAC-SHA-256 is not available", exception);
        }
    }
}
