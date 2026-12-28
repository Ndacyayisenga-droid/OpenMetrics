package com.openmetrics.billing;

import java.io.Serial;

/** The request contradicts the billing state, for example billing is not enabled; answered with {@code 409}. */
class BillingConflictException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    BillingConflictException(final String message) {
        super(message);
    }
}
