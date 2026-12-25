package com.openmetrics.keys;

import java.io.Serial;

/** The request conflicts with the organization's keys, such as one key too many; answered with {@code 409 conflict}. */
final class ApiKeyConflictException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    ApiKeyConflictException(final String message) {
        super(message);
    }
}
