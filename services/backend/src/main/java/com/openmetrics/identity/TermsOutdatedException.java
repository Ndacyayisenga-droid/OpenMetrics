package com.openmetrics.identity;

import java.io.Serial;

/** The version to accept is not the current one, or there are no terms; answered with {@code 409 conflict}. */
class TermsOutdatedException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    TermsOutdatedException(final String message) {
        super(message);
    }
}
