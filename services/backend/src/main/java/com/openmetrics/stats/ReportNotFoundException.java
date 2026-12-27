package com.openmetrics.stats;

import java.io.Serial;

/** No report with this ID; answered with {@code 404}. */
final class ReportNotFoundException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    ReportNotFoundException(final String message) {
        super(message);
    }
}
