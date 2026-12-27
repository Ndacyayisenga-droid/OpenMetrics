package com.openmetrics.ingest;

import com.openmetrics.AddressRange;
import java.time.Duration;
import java.util.List;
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
 * @param serverBodyMaxSize the largest request body accepted with a secret API key, from servers that send batches
 * @param maxConcurrentRequests how many tracking requests are handled at once (the bulkhead); further requests are
 *     refused at once with {@code 503 service_unavailable}, so ingestion cannot take every server thread from the
 *     dashboard
 * @param retryAfter the {@code Retry-After} sent with {@code 503}
 * @param corsMaxAge how long browsers may cache the answer to a CORS preflight request
 * @param keyCacheTtl how long a resolved tracking key (or the answer that a key does not work) is kept in memory;
 *     a rotated, expired or deleted key stops working at most this long after the change
 * @param keyCacheMaxSize how many tracking keys the cache holds at most; the least used are dropped first, so keys
 *     made up by a client cannot fill the memory
 * @param trustedProxies the address ranges (CIDR, for example {@code 10.0.0.0/8}) of the reverse proxies in front
 *     of the backend; only requests from them may set the client address with {@code X-Forwarded-For}
 *     (section 15.2). Empty by default: the connection address is the client.
 * @param rateLimitWindow the length of a rate-limit window; counts start again when it ends
 * @param rateLimitPerClient tracking requests one client address (an IPv6 /64 network) may send per window
 * @param rateLimitPerKey tracking requests one tracking key may receive per window, from all clients together
 * @param rateLimitMaxEntries how many clients and keys the rate limiter tracks at most; the least used are dropped
 *     first, so that many addresses cannot fill the memory
 * @param geoipDatabase the path of the GeoIP database (MMDB, for example DB-IP IP to Country Lite) for the events'
 *     country; empty for none, which leaves every country unknown. The Docker image sets it to the database it
 *     contains.
 */
@ConfigurationProperties("openmetrics.ingest")
public record IngestProperties(
        @DefaultValue("32KB") DataSize browserBodyMaxSize,
        @DefaultValue("512KB") DataSize serverBodyMaxSize,
        @DefaultValue("64") int maxConcurrentRequests,
        @DefaultValue("1s") Duration retryAfter,
        @DefaultValue("1d") Duration corsMaxAge,
        @DefaultValue("1m") Duration keyCacheTtl,
        @DefaultValue("10000") int keyCacheMaxSize,
        @DefaultValue List<String> trustedProxies,
        @DefaultValue("10s") Duration rateLimitWindow,
        @DefaultValue("50") int rateLimitPerClient,
        @DefaultValue("1000") int rateLimitPerKey,
        @DefaultValue("100000") int rateLimitMaxEntries,
        @DefaultValue("") String geoipDatabase) {

    /**
     * Creates the settings.
     *
     * @param browserBodyMaxSize the largest body accepted with a public tracking key; positive
     * @param serverBodyMaxSize the largest body accepted with a secret API key; positive
     * @param maxConcurrentRequests how many tracking requests are handled at once; positive
     * @param retryAfter the {@code Retry-After} sent with {@code 503}; at least one second
     * @param corsMaxAge how long browsers may cache a preflight answer; not negative
     * @param keyCacheTtl how long a key lookup is cached; at least one second and at most one hour
     * @param keyCacheMaxSize how many keys are cached at most; positive
     * @param trustedProxies the reverse proxies' address ranges; each an IP address with an optional prefix length
     * @param rateLimitWindow the length of a rate-limit window; at least one second and at most one hour
     * @param rateLimitPerClient requests per client and window; positive
     * @param rateLimitPerKey requests per key and window; positive
     * @param rateLimitMaxEntries clients and keys tracked at most; positive
     * @param geoipDatabase the GeoIP database's path, or empty
     */
    public IngestProperties {
        Objects.requireNonNull(browserBodyMaxSize, "browserBodyMaxSize must not be null");
        Objects.requireNonNull(serverBodyMaxSize, "serverBodyMaxSize must not be null");
        Objects.requireNonNull(retryAfter, "retryAfter must not be null");
        Objects.requireNonNull(corsMaxAge, "corsMaxAge must not be null");
        Objects.requireNonNull(keyCacheTtl, "keyCacheTtl must not be null");
        trustedProxies = List.copyOf(Objects.requireNonNull(trustedProxies, "trustedProxies must not be null"));
        Objects.requireNonNull(rateLimitWindow, "rateLimitWindow must not be null");
        Objects.requireNonNull(geoipDatabase, "geoipDatabase must not be null");
        if (browserBodyMaxSize.toBytes() <= 0 || browserBodyMaxSize.toBytes() > Integer.MAX_VALUE - 1) {
            throw new IllegalArgumentException("browserBodyMaxSize must be positive and below 2 GB");
        }
        if (serverBodyMaxSize.toBytes() <= 0 || serverBodyMaxSize.toBytes() > Integer.MAX_VALUE - 1) {
            throw new IllegalArgumentException("serverBodyMaxSize must be positive and below 2 GB");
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
        // Fails on a range that is not an IP address literal, at startup rather than on the first request.
        trustedProxies.forEach(AddressRange::parse);
        if (rateLimitWindow.toSeconds() < 1 || rateLimitWindow.compareTo(Duration.ofHours(1)) > 0) {
            throw new IllegalArgumentException("rateLimitWindow must be between one second and one hour");
        }
        if (rateLimitPerClient <= 0 || rateLimitPerKey <= 0 || rateLimitMaxEntries <= 0) {
            throw new IllegalArgumentException("rateLimitPerClient, rateLimitPerKey and rateLimitMaxEntries must be "
                    + "positive");
        }
    }
}
