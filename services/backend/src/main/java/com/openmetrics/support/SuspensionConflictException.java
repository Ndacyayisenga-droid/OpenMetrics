package com.openmetrics.support;

import java.io.Serial;

/** The same scope is already suspended, or the suspension was already lifted; answered with {@code 409 conflict}. */
public final class SuspensionConflictException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    SuspensionConflictException(final String message) {
        super(message);
    }
}
