package com.openmetrics.stats;

/** A site that already has the most shared links ({@code 409 conflict}). */
class SharedLinkConflictException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    SharedLinkConflictException(final String message) {
        super(message);
    }
}
