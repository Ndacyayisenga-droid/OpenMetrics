package com.openelements.openmetrics.identity;

import java.io.Serial;

/** The identity provider could not be reached to read a user's profile; answered with {@code 503}. */
class IdentityProviderUnavailableException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    IdentityProviderUnavailableException(final String message, final Throwable cause) {
        super(message, cause);
    }
}
