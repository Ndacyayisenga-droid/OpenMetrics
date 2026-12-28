package com.openmetrics.billing;

import java.io.Serial;

/** A webhook request without a valid, recent Stripe signature, or with a body that is not an event; {@code 400}. */
class InvalidSignatureException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    InvalidSignatureException(final String message) {
        super(message);
    }
}
