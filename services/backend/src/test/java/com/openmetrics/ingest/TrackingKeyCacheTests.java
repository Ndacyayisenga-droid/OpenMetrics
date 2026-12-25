package com.openmetrics.ingest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.benmanes.caffeine.cache.Ticker;
import com.openmetrics.sites.trackingkeys.ResolvedTrackingKey;
import com.openmetrics.sites.trackingkeys.PersonalDataGuard;
import com.openmetrics.sites.trackingkeys.ValidationMode;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataAccessResourceFailureException;

/**
 * {@link TrackingKeyCache}: lookups are cached for the configured lifetime, both working keys and keys that do not
 * work, so a rotated key stops working within that lifetime; failures and strings that are no key are not cached.
 */
class TrackingKeyCacheTests {

    private static final String KEY = "om_pk_0123456789abcdef";

    private static final ResolvedTrackingKey SITE = new ResolvedTrackingKey(UUID.randomUUID(), UUID.randomUUID(),
            UUID.randomUUID(), "production", Set.of("shop.example.com"), "UTC", ValidationMode.OFF, PersonalDataGuard.WARN);

    /** A lookup over a map of working keys that counts its calls; a {@code null} value makes it fail. */
    private static final class Lookup {

        private final Map<String, @Nullable ResolvedTrackingKey> keys = new HashMap<>();

        private final List<String> calls = new ArrayList<>();

        private boolean failing;

        Optional<ResolvedTrackingKey> resolve(final String key) {
            calls.add(key);
            if (failing) {
                throw new DataAccessResourceFailureException("connection refused");
            }
            return Optional.ofNullable(keys.get(key));
        }
    }

    /** A clock the test moves forward. */
    private final AtomicLong nanos = new AtomicLong();

    private final Lookup lookup = new Lookup();

    private final TrackingKeyCache cache = new TrackingKeyCache(lookup::resolve,
            TestIngestProperties.of("key-cache-ttl", "1m"), (Ticker) nanos::get);

    private void advance(final Duration duration) {
        nanos.addAndGet(duration.toNanos());
    }

    @Test
    void shouldLookUpAKeyOncePerLifetime() {
        // GIVEN
        lookup.keys.put(KEY, SITE);

        // WHEN
        final Optional<ResolvedTrackingKey> first = cache.resolve(KEY);
        advance(Duration.ofSeconds(59));
        final Optional<ResolvedTrackingKey> second = cache.resolve(KEY);

        // THEN
        assertThat(first).as("first").contains(SITE);
        assertThat(second).as("second, from the cache").contains(SITE);
        assertThat(lookup.calls).as("lookups").containsExactly(KEY);
    }

    @Test
    void shouldStopAcceptingARotatedKeyWhenItsLifetimeEnds() {
        // GIVEN: the key is cached, then rotated out
        lookup.keys.put(KEY, SITE);
        cache.resolve(KEY);
        lookup.keys.remove(KEY);

        // WHEN
        final Optional<ResolvedTrackingKey> withinLifetime = cache.resolve(KEY);
        advance(Duration.ofSeconds(61));
        final Optional<ResolvedTrackingKey> afterLifetime = cache.resolve(KEY);

        // THEN
        assertThat(withinLifetime).as("within the lifetime").contains(SITE);
        assertThat(afterLifetime).as("after the lifetime").isEmpty();
    }

    @Test
    void shouldStopAcceptingARotatedKeyEvenWhileItIsInUse() {
        // GIVEN: the key is cached, rotated out, and still sent all the time
        lookup.keys.put(KEY, SITE);
        cache.resolve(KEY);
        lookup.keys.remove(KEY);
        advance(Duration.ofSeconds(40));
        cache.resolve(KEY);

        // WHEN: the lifetime counts from the lookup, not from the last use
        advance(Duration.ofSeconds(30));
        final Optional<ResolvedTrackingKey> resolved = cache.resolve(KEY);

        // THEN
        assertThat(resolved).as("70 seconds after the lookup").isEmpty();
    }

    @Test
    void shouldCacheThatAKeyDoesNotWork() {
        // WHEN
        final Optional<ResolvedTrackingKey> first = cache.resolve(KEY);
        final Optional<ResolvedTrackingKey> second = cache.resolve(KEY);

        // THEN
        assertThat(first).as("first").isEmpty();
        assertThat(second).as("second").isEmpty();
        assertThat(lookup.calls).as("lookups").containsExactly(KEY);
    }

    @Test
    void shouldNotCacheAFailedLookup() {
        // GIVEN
        lookup.keys.put(KEY, SITE);
        lookup.failing = true;

        // WHEN / THEN
        assertThatThrownBy(() -> cache.resolve(KEY)).as("while PostgreSQL is unreachable")
                .isInstanceOf(DataAccessResourceFailureException.class);
        lookup.failing = false;
        assertThat(cache.resolve(KEY)).as("once it is back").contains(SITE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "om_pk_", "om_pk_short", "om_pk_0123456789abcde!", "om_sk_0123456789abcdef",
        "OM_PK_0123456789abcdef", " om_pk_0123456789abcdef"})
    void shouldRefuseStringsThatAreNoKeyWithoutALookup(final String key) {
        // WHEN
        final Optional<ResolvedTrackingKey> resolved = cache.resolve(key);

        // THEN
        assertThat(resolved).as("resolved").isEmpty();
        assertThat(lookup.calls).as("lookups").isEmpty();
    }

    @Test
    void shouldRefuseKeysLongerThanTheFormatWithoutALookup() {
        // WHEN
        final Optional<ResolvedTrackingKey> resolved = cache.resolve("om_pk_" + "a".repeat(65));

        // THEN
        assertThat(resolved).as("resolved").isEmpty();
        assertThat(lookup.calls).as("lookups").isEmpty();
    }
}
