package com.openmetrics.identity;

import com.openmetrics.identity.IdentityProviderAdmin.SecondFactor;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Tells whether a user has a second factor set up at the identity provider, for organizations that require
 * two-factor authentication (C5). The answer is kept for a while, so not every request asks the provider: a second
 * factor for {@link #SET_UP_FOR}, its absence only for {@link #MISSING_FOR}, so a user who has just set one up gets in
 * at once.
 */
@Service
public class SecondFactors {

    /** How long a user who has a second factor is not asked again. */
    static final Duration SET_UP_FOR = Duration.ofMinutes(5);

    /** How long a user without a second factor is not asked again. */
    static final Duration MISSING_FOR = Duration.ofSeconds(10);

    /** More users than this in the cache empties it, so it cannot grow without bound. */
    private static final int MAX_CACHED = 10_000;

    private final IdentityProviderAdmin admin;

    private final JdbcTemplate jdbc;

    private final Clock clock;

    private final Map<UUID, Cached> cache = new ConcurrentHashMap<>();

    SecondFactors(final IdentityProviderAdmin admin, final JdbcTemplate jdbc, final Clock clock) {
        this.admin = Objects.requireNonNull(admin, "admin must not be null");
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * Returns whether the user has a second factor.
     *
     * @param userId the user
     * @return the answer; {@link SecondFactor#UNKNOWN} if no admin access to the provider is configured
     * @throws RuntimeException mapped to {@code 503 service_unavailable} if the provider cannot be reached
     */
    public SecondFactor check(final UUID userId) {
        Objects.requireNonNull(userId, "userId must not be null");
        final Instant now = clock.instant();
        final Cached cached = cache.get(userId);
        if (cached != null && cached.until().isAfter(now)) {
            return cached.answer();
        }
        final Optional<String> subject = jdbc.queryForList("SELECT idp_subject FROM users WHERE id = ?", String.class,
                userId).stream().findFirst();
        if (subject.isEmpty()) {
            return SecondFactor.MISSING;
        }
        final SecondFactor answer = admin.secondFactor(subject.get());
        if (answer != SecondFactor.UNKNOWN) {
            if (cache.size() >= MAX_CACHED) {
                cache.clear();
            }
            cache.put(userId, new Cached(answer, now.plus(answer == SecondFactor.SET_UP ? SET_UP_FOR : MISSING_FOR)));
        }
        return answer;
    }

    private record Cached(SecondFactor answer, Instant until) {
    }
}
