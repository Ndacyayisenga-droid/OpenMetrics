package com.openmetrics.schemas;

import java.io.Serial;

/** Answered with {@code 403 forbidden} by {@link EventSchemasExceptionHandler}. */
final class EventSchemaForbiddenException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    EventSchemaForbiddenException(final String message) {
        super(message);
    }
}
