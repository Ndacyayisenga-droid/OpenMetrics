package com.openmetrics.keys;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * A secret API key that {@link ApiKeyAuthenticator#identify} found: who it is and what it may do, without a rate
 * limit decision.
 *
 * @param id the key
 * @param organizationId the organization the key belongs to; the caller may act on its data only
 * @param scopes what the key may do
 */
public record IdentifiedApiKey(UUID id, UUID organizationId, Set<ApiKeyScope> scopes) {

    /**
     * Creates a found key.
     *
     * @param id the key
     * @param organizationId its organization
     * @param scopes its scopes; copied
     */
    public IdentifiedApiKey {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        scopes = Set.copyOf(Objects.requireNonNull(scopes, "scopes must not be null"));
    }
}
