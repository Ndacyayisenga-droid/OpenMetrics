package com.openmetrics.stats;

import java.io.Serial;

/** No annotation of the site has the ID; answered with {@code 404}. */
final class AnnotationNotFoundException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    AnnotationNotFoundException(final String message) {
        super(message);
    }
}
