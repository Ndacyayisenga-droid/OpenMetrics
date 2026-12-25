package com.openmetrics.keys;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * The authentication of a request made with a secret API key: set for the Stats API requests that a key with the
 * {@code stats:read} scope makes. Controllers that accept keys read it with {@link #current()} and then act on the
 * key's organization only.
 */
public final class ApiKeyAuthentication extends AbstractAuthenticationToken {

    private static final long serialVersionUID = 1L;

    private final transient AuthenticatedApiKey apiKey;

    ApiKeyAuthentication(final AuthenticatedApiKey apiKey) {
        super(List.of());
        this.apiKey = Objects.requireNonNull(apiKey, "apiKey must not be null");
        setAuthenticated(true);
    }

    /**
     * Returns the API key of the current request.
     *
     * @return the key, or empty if the request was not made with one (a user's access token)
     */
    public static Optional<AuthenticatedApiKey> current() {
        final Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication instanceof final ApiKeyAuthentication key ? Optional.of(key.apiKey) : Optional.empty();
    }

    /**
     * Returns the accepted key.
     *
     * @return the key
     */
    public AuthenticatedApiKey apiKey() {
        return apiKey;
    }

    /** The key's ID; the secret is never kept. */
    @Override
    public Object getPrincipal() {
        return apiKey.id();
    }

    /** No credentials are kept after authentication. */
    @Override
    public Object getCredentials() {
        return "";
    }

    @Override
    public boolean equals(final Object other) {
        return other instanceof final ApiKeyAuthentication that && apiKey.equals(that.apiKey);
    }

    @Override
    public int hashCode() {
        return apiKey.hashCode();
    }

    @Override
    public String toString() {
        return "ApiKeyAuthentication[id=" + apiKey.id() + ", organizationId=" + apiKey.organizationId() + "]";
    }
}
