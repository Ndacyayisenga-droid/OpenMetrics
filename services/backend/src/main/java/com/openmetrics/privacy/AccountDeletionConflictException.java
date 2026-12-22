package com.openmetrics.privacy;

import java.io.Serial;

/** An account cannot be deleted in its current state; answered with {@code 409 conflict}. */
final class AccountDeletionConflictException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    AccountDeletionConflictException(final String message) {
        super(message);
    }
}
