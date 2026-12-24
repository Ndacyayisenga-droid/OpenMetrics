package com.openmetrics.stats;

import java.io.Serial;

/** A viewer tried to change or delete an annotation another member added; answered with {@code 403}. */
final class AnnotationForbiddenException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    AnnotationForbiddenException(final String message) {
        super(message);
    }
}
