package com.openmetrics.stats;

import java.io.Serial;

/** Saving the report contradicts the site's reports, for example a name already in use; answered with {@code 409}. */
final class ReportConflictException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    ReportConflictException(final String message) {
        super(message);
    }
}
