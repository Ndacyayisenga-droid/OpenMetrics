package com.openmetrics.stats;

/** A caller whose role does not allow managing shared links ({@code 403 forbidden}). */
class SharedLinkForbiddenException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    SharedLinkForbiddenException(final String message) {
        super(message);
    }
}
