package com.openmetrics.identity;

import java.io.Serial;

/** The session is not one of the caller's; answered with {@code 404 not_found}. */
class SessionNotFoundException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    SessionNotFoundException() {
        super("Resource not found");
    }
}
