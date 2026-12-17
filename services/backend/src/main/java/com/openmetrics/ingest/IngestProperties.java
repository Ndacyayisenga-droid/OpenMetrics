package com.openmetrics.ingest;

import java.time.Duration;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;

/**
 * Settings of the tracking endpoint, bound from {@code openmetrics.ingest} (environment variables
 * {@code OPENMETRICS_INGEST_...}). The ingest module has its own namespace so it can run on its own instances
 * (docs/ARCHITECTURE.md, section 5.3).
 *
 * @param browserBodyMaxSize the largest request body accepted with a public tracking key; larger bodies are
 *     refused with {@code 413 payload_too_large} before they are parsed (tracking protocol, {@code x-limits})
 * @param maxConcurrentRequests how many tracking requests are handled at once (the bulkhead); further requests are
 *     refused at once with {@code 503 service_unavailable}, so ingestion cannot take every server thread from the
 *     dashboard
 * @param retryAfter the {@code Retry-After} sent with {@code 503}
 * @param corsMaxAge how long browsers may cache the answer to a CORS preflight request
 * @param keyCacheTtl how long a resolved tracking key (or the answer that a key does not work) is kept in memory;
 *     a rotated, expired or deleted key stops working at most this long after the change
 * @param keyCacheMaxSize how many tracking keys the cache holds at most; the least used are dropped first, so keys
 *     made up by a client cannot fill the memory
 */
@ConfigurationProperties("openmetrics.ingest")
public record IngestProperties(
        @DefaultValue("32KB") DataSize browserBodyMaxSize,
        @DefaultValue("64") int maxConcurrentRequests,
        @DefaultValue("1s") Duration retryAfter,
        @DefaultValue("1d") Duration corsMaxAge,
        @DefaultValue("1m") Duration keyCacheTtl,
        @DefaultValue("10000") int keyCacheMaxSize) {

    /**
     * Creates the settings.
     *
     * @param browserBodyMaxSize the largest body accepted with a public tracking key; positive
     * @param maxConcurrentRequests how many tracking requests are handled at once; positive
     * @param retryAfter the {@code Retry-After} sent with {@code 503}; at least one second
     * @param corsMaxAge how long browsers may cache a preflight answer; not negative
     * @param keyCacheTtl how long a key lookup is cached; at least one second and at most one hour
     * @param keyCacheMaxSize how many keys are cached at most; positive
     */
    public IngestProperties {
        Objects.requireNonNull(browserBodyMaxSize, "browserBodyMaxSize must not be null");
        Objects.requireNonNull(retryAfter, "retryAfter must not be null");
        Objects.requireNonNull(corsMaxAge, "corsMaxAge must not be null");
        Objects.requireNonNull(keyCacheTtl, "keyCacheTtl must not be null");
        if (browserBodyMaxSize.toBytes() <= 0 || browserBodyMaxSize.toBytes() > Integer.MAX_VALUE - 1) {
            throw new IllegalArgumentException("browserBodyMaxSize must be positive and below 2 GB");
        }
        if (maxConcurrentRequests <= 0) {
            throw new IllegalArgumentException("maxConcurrentRequests must be positive");
        }
        if (retryAfter.toSeconds() < 1) {
            throw new IllegalArgumentException("retryAfter must be at least one second");
        }
        if (corsMaxAge.isNegative()) {
            throw new IllegalArgumentException("corsMaxAge must not be negative");
        }
        if (keyCacheTtl.toSeconds() < 1 || keyCacheTtl.compareTo(Duration.ofHours(1)) > 0) {
            throw new IllegalArgumentException("keyCacheTtl must be between one second and one hour");
        }
        if (keyCacheMaxSize <= 0) {
            throw new IllegalArgumentException("keyCacheMaxSize must be positive");
        }
    }
}
