package com.openmetrics.identity;

import java.io.Serial;

/** The signed-in account is blocked because its deletion was requested; answered with {@code 403 account_disabled}. */
class AccountDisabledException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    AccountDisabledException() {
        super("The account is being deleted.");
    }
}
