package com.openmetrics.ingest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.benmanes.caffeine.cache.Ticker;
import com.openmetrics.keys.ApiKeyScope;
import com.openmetrics.keys.IdentifiedApiKey;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataAccessResourceFailureException;

/**
 * {@link ProxyKeyCache}: a proxy's key is looked up once per lifetime, also when it does not work, so a revoked key
 * stops working within that lifetime; failures and strings that are no key are not cached.
 */
class ProxyKeyCacheTests {

    private static final String SECRET = "om_sk_" + "Ab1".repeat(13) + "C";

    private static final IdentifiedApiKey KEY = new IdentifiedApiKey(UUID.randomUUID(), UUID.randomUUID(),
            Set.of(ApiKeyScope.EVENTS_WRITE));

    /** A lookup over a map of working keys that counts its calls. */
    private static final class Lookup {

        private final Map<String, IdentifiedApiKey> keys = new HashMap<>();

        private final List<String> calls = new ArrayList<>();

        private boolean failing;

        Optional<IdentifiedApiKey> identify(final String secret) {
            calls.add(secret);
            if (failing) {
                throw new DataAccessResourceFailureException("connection refused");
            }
            return Optional.ofNullable(keys.get(secret));
        }
    }

    private final AtomicLong nanos = new AtomicLong();

    private final Lookup lookup = new Lookup();

    private final ProxyKeyCache cache = new ProxyKeyCache(lookup::identify,
            TestIngestProperties.of("key-cache-ttl", "1m"), (Ticker) nanos::get);

    private void advance(final Duration duration) {
        nanos.addAndGet(duration.toNanos());
    }

    @Test
    void shouldLookUpAKeyOncePerLifetime() {
        // GIVEN
        lookup.keys.put(SECRET, KEY);

        // WHEN
        final Optional<IdentifiedApiKey> first = cache.identify(SECRET);
        advance(Duration.ofSeconds(59));
        final Optional<IdentifiedApiKey> second = cache.identify(SECRET);

        // THEN
        assertThat(first).as("first").contains(KEY);
        assertThat(second).as("second, from the cache").contains(KEY);
        assertThat(lookup.calls).as("lookups").containsExactly(SECRET);
    }

    @Test
    void shouldStopAcceptingARevokedKeyWhenItsLifetimeEnds() {
        // GIVEN: the key is cached, then revoked
        lookup.keys.put(SECRET, KEY);
        cache.identify(SECRET);
        lookup.keys.remove(SECRET);

        // WHEN
        final Optional<IdentifiedApiKey> withinLifetime = cache.identify(SECRET);
        advance(Duration.ofSeconds(61));
        final Optional<IdentifiedApiKey> afterLifetime = cache.identify(SECRET);

        // THEN
        assertThat(withinLifetime).as("within the lifetime").contains(KEY);
        assertThat(afterLifetime).as("after the lifetime").isEmpty();
    }

    @Test
    void shouldCacheThatAKeyDoesNotWork() {
        // WHEN
        cache.identify(SECRET);
        final Optional<IdentifiedApiKey> second = cache.identify(SECRET);

        // THEN
        assertThat(second).as("second").isEmpty();
        assertThat(lookup.calls).as("lookups").containsExactly(SECRET);
    }

    @Test
    void shouldNotCacheAFailedLookup() {
        // GIVEN
        lookup.keys.put(SECRET, KEY);
        lookup.failing = true;

        // WHEN / THEN
        assertThatThrownBy(() -> cache.identify(SECRET)).as("while PostgreSQL is unreachable")
                .isInstanceOf(DataAccessResourceFailureException.class);
        lookup.failing = false;
        assertThat(cache.identify(SECRET)).as("once it is back").contains(KEY);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "om_sk_", "om_sk_short", "om_pk_0123456789abcdef", " om_sk_Ab1Ab1Ab1Ab1Ab1Ab1Ab1Ab1Ab1Ab1Ab1Ab1Ab1C",
        "om_sk_Ab1Ab1Ab1Ab1Ab1Ab1Ab1Ab1Ab1Ab1Ab1Ab1Ab1C!"})
    void shouldRefuseStringsThatAreNoKeyWithoutALookup(final String secret) {
        // WHEN
        final Optional<IdentifiedApiKey> key = cache.identify(secret);

        // THEN
        assertThat(key).as("key").isEmpty();
        assertThat(lookup.calls).as("lookups").isEmpty();
    }
}
