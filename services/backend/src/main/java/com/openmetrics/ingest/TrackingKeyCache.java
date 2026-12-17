package com.openmetrics.ingest;

import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.LoadingCache;
import com.github.benmanes.caffeine.cache.Ticker;
import com.openmetrics.sites.trackingkeys.ResolvedTrackingKey;
import com.openmetrics.sites.trackingkeys.TrackingKeyLookup;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Resolves tracking keys through the {@code sites :: tracking-keys} interface, with a short-lived in-process cache in
 * front of it (docs/ARCHITECTURE.md, sections 5.3 and 5.4), so most tracking requests do not reach PostgreSQL.
 *
 * <p>Both answers are cached for {@link IngestProperties#keyCacheTtl()}: a working key and the answer that a key
 * does not work. A rotated, expired or deleted key therefore stops working at most that long after the change, and
 * a new key works at once (it was never looked up before). A failed lookup is not cached; its exception reaches the
 * caller. Strings that cannot be a tracking key are refused without a lookup and are not cached, and the cache holds
 * at most {@link IngestProperties#keyCacheMaxSize()} keys.
 */
@Component
class TrackingKeyCache {

    /** The format of a public tracking key (column {@code tracking_keys.key}). */
    private static final Pattern KEY = Pattern.compile("^om_pk_[A-Za-z0-9]{16,64}$");

    private final LoadingCache<String, Optional<ResolvedTrackingKey>> cache;

    @Autowired
    TrackingKeyCache(final TrackingKeyLookup lookup, final IngestProperties properties) {
        this(Objects.requireNonNull(lookup, "lookup must not be null")::resolve, properties, Ticker.systemTicker());
    }

    /**
     * Creates a cache.
     *
     * @param lookup resolves a key that is not cached; may throw
     * @param properties the cache's lifetime and size
     * @param ticker the clock of the cache's lifetime
     */
    TrackingKeyCache(final Function<String, Optional<ResolvedTrackingKey>> lookup,
            final IngestProperties properties, final Ticker ticker) {
        Objects.requireNonNull(lookup, "lookup must not be null");
        Objects.requireNonNull(properties, "properties must not be null");
        Objects.requireNonNull(ticker, "ticker must not be null");
        this.cache = Caffeine.newBuilder()
                .expireAfterWrite(properties.keyCacheTtl())
                .maximumSize(properties.keyCacheMaxSize())
                .ticker(ticker)
                .build(lookup::apply);
    }

    /**
     * Resolves a tracking key.
     *
     * @param key the key sent by the client
     * @return what the key stands for, or empty if it does not work
     * @throws RuntimeException if the key had to be looked up and the lookup failed (for example
     *     {@code DataAccessException} while PostgreSQL is unreachable)
     */
    Optional<ResolvedTrackingKey> resolve(final String key) {
        Objects.requireNonNull(key, "key must not be null");
        if (!KEY.matcher(key).matches()) {
            return Optional.empty();
        }
        return cache.get(key);
    }
}
