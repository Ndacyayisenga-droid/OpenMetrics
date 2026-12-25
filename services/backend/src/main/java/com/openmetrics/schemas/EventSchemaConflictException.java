package com.openmetrics.schemas;

import java.io.Serial;

/** Answered with {@code 409 conflict} by {@link EventSchemasExceptionHandler}. */
final class EventSchemaConflictException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    EventSchemaConflictException(final String message) {
        super(message);
    }
}
