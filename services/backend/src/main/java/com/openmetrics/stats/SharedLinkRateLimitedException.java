package com.openmetrics.stats;

/** A shared link over one of its limits ({@code 429 rate_limited}, with {@code Retry-After}). */
class SharedLinkRateLimitedException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final long retryAfterSeconds;

    SharedLinkRateLimitedException(final String message, final long retryAfterSeconds) {
        super(message);
        this.retryAfterSeconds = retryAfterSeconds;
    }

    /** Whole seconds until the window ends, at least 1. */
    long retryAfterSeconds() {
        return retryAfterSeconds;
    }
}
