package com.openmetrics.privacy;

import java.io.Serial;

/** A data deletion that the site's open deletions do not allow: {@code 409 conflict}. */
final class DataDeletionConflictException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    DataDeletionConflictException(final String message) {
        super(message);
    }
}
