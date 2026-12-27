package com.openmetrics.stats;

/**
 * A shared link with a password, asked for its numbers without the password or a grant that works
 * ({@code 403 forbidden}).
 */
class SharedLinkLockedException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    SharedLinkLockedException(final String message) {
        super(message);
    }
}
