package com.openmetrics.schemas;

import java.io.Serial;

/** Answered with {@code 404 not_found} by {@link EventSchemasExceptionHandler}. */
final class EventSchemaNotFoundException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    EventSchemaNotFoundException(final String message) {
        super(message);
    }
}
