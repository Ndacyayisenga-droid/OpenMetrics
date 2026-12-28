package com.openmetrics.identity;

import java.io.Serial;

/** The identity provider could not be reached, or is needed without admin access configured; answered with {@code 503}. */
class IdentityProviderUnavailableException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    IdentityProviderUnavailableException(final String message, final Throwable cause) {
        super(message, cause);
    }

    IdentityProviderUnavailableException(final String message) {
        super(message);
    }
}
