package com.openmetrics.keys;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * A secret API key that {@link ApiKeyAuthenticator} accepted.
 *
 * @param id the key
 * @param organizationId the organization the key belongs to; the caller may act on its data only
 * @param scopes what the key may do
 * @param rateLimit the key's rate limit after this request, for the {@code RateLimit-*} headers
 */
public record AuthenticatedApiKey(UUID id, UUID organizationId, Set<ApiKeyScope> scopes, RateLimit rateLimit) {

    /**
     * A key's rate limit in the current window.
     *
     * @param limit requests allowed per window
     * @param remaining requests left in the window
     * @param resetSeconds whole seconds until the window ends, at least 1
     */
    public record RateLimit(int limit, int remaining, long resetSeconds) {
    }

    /**
     * Creates an accepted key.
     *
     * @param id the key
     * @param organizationId its organization
     * @param scopes its scopes; copied
     * @param rateLimit its rate limit
     */
    public AuthenticatedApiKey {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        scopes = Set.copyOf(Objects.requireNonNull(scopes, "scopes must not be null"));
        Objects.requireNonNull(rateLimit, "rateLimit must not be null");
    }
}
