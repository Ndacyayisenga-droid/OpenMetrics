package com.openmetrics.ingest;

import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.LoadingCache;
import com.github.benmanes.caffeine.cache.Ticker;
import com.openmetrics.keys.ApiKeyAuthenticator;
import com.openmetrics.keys.IdentifiedApiKey;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Checks the secret API keys of first-party proxies (Phase 3, T8) through the {@link ApiKeyAuthenticator}, with a
 * short-lived in-process cache in front of it, like the {@link TrackingKeyCache}: a proxy sends its key with every
 * visitor's request, so the key cannot be looked up, rate limited and recorded each time.
 *
 * <p>Both answers are cached for {@link IngestProperties#keyCacheTtl()}: a working key and the answer that a key
 * does not work. A revoked or rotated key therefore stops working at most that long after the change. A failed lookup
 * is not cached; its exception reaches the caller. Strings that cannot be a key are refused without a lookup and are
 * not cached, and the cache holds at most {@link IngestProperties#keyCacheMaxSize()} keys. Secrets are kept in
 * memory only.
 */
@Component
class ProxyKeyCache {

    private final LoadingCache<String, Optional<IdentifiedApiKey>> cache;

    @Autowired
    ProxyKeyCache(final ApiKeyAuthenticator authenticator, final IngestProperties properties) {
        this(Objects.requireNonNull(authenticator, "authenticator must not be null")::identify, properties,
                Ticker.systemTicker());
    }

    /**
     * Creates a cache.
     *
     * @param lookup finds a key that is not cached; may throw
     * @param properties the cache's lifetime and size
     * @param ticker the clock of the cache's lifetime
     */
    ProxyKeyCache(final Function<String, Optional<IdentifiedApiKey>> lookup, final IngestProperties properties,
            final Ticker ticker) {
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
     * Finds the key of a secret.
     *
     * @param secret the value of the proxy's header
     * @return the key, or empty if it does not work
     * @throws RuntimeException if the key had to be looked up and the lookup failed (for example
     *     {@code DataAccessException} while PostgreSQL is unreachable)
     */
    Optional<IdentifiedApiKey> identify(final String secret) {
        Objects.requireNonNull(secret, "secret must not be null");
        if (!ApiKeyAuthenticator.isWellFormed(secret)) {
            return Optional.empty();
        }
        return cache.get(secret);
    }
}
