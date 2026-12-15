package com.openelements.openmetrics.sites;

import java.io.Serial;

/** The request contradicts the site's current state, for example a hostname already in use; answered with {@code 409}. */
final class SiteConflictException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    SiteConflictException(final String message) {
        super(message);
    }
}
