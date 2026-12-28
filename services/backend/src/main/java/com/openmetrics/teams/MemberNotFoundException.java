package com.openmetrics.teams;

import java.io.Serial;

/** The user is not a member of the organization; answered with {@code 404 not_found}. */
final class MemberNotFoundException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    MemberNotFoundException(final String message) {
        super(message);
    }
}
