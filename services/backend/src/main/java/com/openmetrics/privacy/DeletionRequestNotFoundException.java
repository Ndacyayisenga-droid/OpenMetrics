package com.openmetrics.privacy;

import java.io.Serial;

/**
 * The deletion request does not exist, is not one the user may read, or ended more than 90 days ago; answered with
 * {@code 404 not_found}, so requests of others cannot be discovered.
 */
final class DeletionRequestNotFoundException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    DeletionRequestNotFoundException() {
        this("The deletion request does not exist or is not visible to you.");
    }

    DeletionRequestNotFoundException(final String message) {
        super(message);
    }
}
