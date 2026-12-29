package com.openmetrics.admin;

import java.io.Serial;

/** A change the current state no longer allows, such as cancelling a deletion too late: {@code 409 conflict}. */
final class AdminConflictException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    AdminConflictException(final String message) {
        super(message);
    }
}
