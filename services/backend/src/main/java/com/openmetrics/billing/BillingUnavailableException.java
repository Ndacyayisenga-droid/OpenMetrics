package com.openmetrics.billing;

import java.io.Serial;
import org.jspecify.annotations.Nullable;

/** Stripe could not be reached, refused a request or answered unexpectedly; answered with {@code 503}. */
class BillingUnavailableException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    BillingUnavailableException(final String message, final @Nullable Throwable cause) {
        super(message, cause);
    }
}
