package com.openmetrics.keys;

import java.io.Serial;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * A presented secret API key was refused by {@link ApiKeyAuthenticator}. The caller answers with the reason's code
 * (contracts/reason-codes.yaml): {@code 401 invalid_key}, {@code 403 insufficient_scope} or
 * {@code 429 rate_limited} with {@link #rateLimit()}.
 */
public final class ApiKeyRefusedException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    /** Why a key was refused. */
    public enum Reason {
        /** The key is malformed, unknown, revoked, or a previous secret whose grace period ended. */
        INVALID,
        /** The key works but lacks the scope the request needs. */
        INSUFFICIENT_SCOPE,
        /** The key made more requests in the current window than its limit allows. */
        RATE_LIMITED
    }

    private final Reason reason;

    private final transient AuthenticatedApiKey.@Nullable RateLimit rateLimit;

    ApiKeyRefusedException(final Reason reason, final AuthenticatedApiKey.@Nullable RateLimit rateLimit) {
        super(switch (Objects.requireNonNull(reason, "reason must not be null")) {
            case INVALID -> "The API key is not valid.";
            case INSUFFICIENT_SCOPE -> "The API key lacks the required scope.";
            case RATE_LIMITED -> "The API key made too many requests.";
        });
        this.reason = reason;
        this.rateLimit = rateLimit;
    }

    /**
     * Returns why the key was refused.
     *
     * @return the reason
     */
    public Reason reason() {
        return reason;
    }

    /**
     * Returns the key's rate limit, for the {@code RateLimit-*} and {@code Retry-After} headers.
     *
     * @return the rate limit, or {@code null} for an invalid key, which has none
     */
    public AuthenticatedApiKey.@Nullable RateLimit rateLimit() {
        return rateLimit;
    }
}
