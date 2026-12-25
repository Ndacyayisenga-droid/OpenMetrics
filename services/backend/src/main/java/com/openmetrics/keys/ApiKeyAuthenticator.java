package com.openmetrics.keys;

import com.openmetrics.keys.ApiKeyRefusedException.Reason;
import com.openmetrics.keys.ApiKeyRepository.Match;
import java.util.Objects;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * Authenticates a presented secret API key: the published interface of the API keys module for the endpoints that
 * accept keys (server-side tracking, the public Stats API). A key is accepted when its current secret, or its
 * previous secret in the grace period after a rotation, matches, it is not revoked, it is within its rate limit and
 * it has the scope the request needs. Revocation takes effect with the next request, since nothing is cached.
 *
 * <pre>{@code
 * AuthenticatedApiKey key = authenticator.authenticate(bearerToken, ApiKeyScope.STATS_READ);
 * // read data of key.organizationId() only
 * }</pre>
 */
@Service
public class ApiKeyAuthenticator {

    private final ApiKeyRepository keys;

    private final ApiKeyRateLimiter rateLimiter;

    ApiKeyAuthenticator(final ApiKeyRepository keys, final ApiKeyRateLimiter rateLimiter) {
        this.keys = Objects.requireNonNull(keys, "keys must not be null");
        this.rateLimiter = Objects.requireNonNull(rateLimiter, "rateLimiter must not be null");
    }

    /**
     * Accepts or refuses a presented key, and counts the request against its rate limit.
     *
     * @param secret the presented value, for example the bearer token
     * @param scope the scope the request needs
     * @return the key
     * @throws ApiKeyRefusedException if the key is invalid, over its rate limit or lacks the scope (checked in this
     *     order, so a key without the scope still counts against its limit)
     */
    public AuthenticatedApiKey authenticate(final String secret, final ApiKeyScope scope) {
        Objects.requireNonNull(secret, "secret must not be null");
        Objects.requireNonNull(scope, "scope must not be null");
        if (!ApiKeySecrets.isWellFormed(secret)) {
            throw new ApiKeyRefusedException(Reason.INVALID, null);
        }
        final Match match = keys.findByHash(ApiKeySecrets.hash(secret))
                .orElseThrow(() -> new ApiKeyRefusedException(Reason.INVALID, null));
        final ApiKeyRateLimiter.Decision decision = rateLimiter.hit(match.id());
        if (!decision.allowed()) {
            throw new ApiKeyRefusedException(Reason.RATE_LIMITED, decision.rateLimit());
        }
        if (!match.scopes().contains(scope)) {
            throw new ApiKeyRefusedException(Reason.INSUFFICIENT_SCOPE, decision.rateLimit());
        }
        keys.touch(match.id());
        return new AuthenticatedApiKey(match.id(), match.organizationId(), match.scopes(), decision.rateLimit());
    }

    /**
     * Finds the key a secret belongs to, without counting the request against the key's rate limit: for callers that
     * cache the answer and limit requests themselves (a first-party proxy's key, which ingest checks at most once per
     * cache lifetime). Records the use, as {@link #authenticate} does.
     *
     * @param secret the presented value
     * @return the key, or empty if the secret is not well-formed, unknown, revoked or a previous secret whose grace
     *     period ended
     */
    public Optional<IdentifiedApiKey> identify(final String secret) {
        Objects.requireNonNull(secret, "secret must not be null");
        if (!ApiKeySecrets.isWellFormed(secret)) {
            return Optional.empty();
        }
        return keys.findByHash(ApiKeySecrets.hash(secret)).map(match -> {
            keys.touch(match.id());
            return new IdentifiedApiKey(match.id(), match.organizationId(), match.scopes());
        });
    }

    /**
     * Tells whether a value has the form of a secret API key ({@code om_sk_} and 40 letters and digits), without a
     * lookup.
     *
     * @param secret the presented value
     * @return whether it could be a key
     */
    public static boolean isWellFormed(final String secret) {
        return ApiKeySecrets.isWellFormed(Objects.requireNonNull(secret, "secret must not be null"));
    }
}
