package com.openmetrics.stats;

/** A shared link that does not exist, was revoked or has expired, or a site the caller may not read ({@code 404 not_found}). */
class SharedLinkNotFoundException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    SharedLinkNotFoundException(final String message) {
        super(message);
    }
}
