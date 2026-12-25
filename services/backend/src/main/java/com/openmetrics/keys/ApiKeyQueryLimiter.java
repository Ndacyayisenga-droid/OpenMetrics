package com.openmetrics.keys;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Limits how many Stats API requests one secret API key has running at the same time
 * ({@link KeysProperties#statsQueriesPerKey()}), so that one key cannot take all query capacity. Per process; a key
 * with nothing running is not tracked.
 */
final class ApiKeyQueryLimiter {

    private final Map<UUID, Integer> running = new ConcurrentHashMap<>();

    private final int perKey;

    ApiKeyQueryLimiter(final int perKey) {
        if (perKey < 1) {
            throw new IllegalArgumentException("perKey must be positive");
        }
        this.perKey = perKey;
    }

    /**
     * Starts a request of the key if it has fewer than the limit running.
     *
     * @param keyId the key
     * @return {@code true} if the request may run; it must then call {@link #release} when it ends
     */
    boolean tryAcquire(final UUID keyId) {
        Objects.requireNonNull(keyId, "keyId must not be null");
        final boolean[] acquired = {false};
        running.compute(keyId, (ignored, count) -> {
            final int current = count == null ? 0 : count;
            if (current >= perKey) {
                return count;
            }
            acquired[0] = true;
            return current + 1;
        });
        return acquired[0];
    }

    /**
     * Ends a request that {@link #tryAcquire} started.
     *
     * @param keyId the key
     */
    void release(final UUID keyId) {
        Objects.requireNonNull(keyId, "keyId must not be null");
        running.computeIfPresent(keyId, (ignored, count) -> count <= 1 ? null : count - 1);
    }

    /** The keys that have requests running, for tests. */
    int tracked() {
        return running.size();
    }
}
