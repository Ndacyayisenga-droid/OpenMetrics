package com.openelements.openmetrics.identity;

import java.io.Serial;

/** The signed-in account's email address is not verified; answered with {@code 403}. */
class EmailNotVerifiedException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    EmailNotVerifiedException() {
        super("The email address of the account is not verified.");
    }
}
