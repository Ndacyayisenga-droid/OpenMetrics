package com.openmetrics.stats;

import java.io.Serial;

/** The user may not change or delete the report; answered with {@code 403}. */
final class ReportForbiddenException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    ReportForbiddenException(final String message) {
        super(message);
    }
}
