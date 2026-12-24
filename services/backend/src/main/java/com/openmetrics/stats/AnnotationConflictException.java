package com.openmetrics.stats;

import java.io.Serial;

/** The site already has the most annotations it may have; answered with {@code 409}. */
final class AnnotationConflictException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    AnnotationConflictException(final String message) {
        super(message);
    }
}
