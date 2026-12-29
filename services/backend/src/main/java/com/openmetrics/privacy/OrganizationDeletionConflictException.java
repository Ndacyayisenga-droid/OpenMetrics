package com.openmetrics.privacy;

import java.io.Serial;

/** An organization cannot be deleted in its current state; answered with {@code 409 conflict}. */
final class OrganizationDeletionConflictException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    OrganizationDeletionConflictException(final String message) {
        super(message);
    }
}
