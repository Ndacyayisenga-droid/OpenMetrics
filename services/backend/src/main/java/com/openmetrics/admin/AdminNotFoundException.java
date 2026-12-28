package com.openmetrics.admin;

import java.io.Serial;

/** No such organization, override or flag: answered with {@code 404 not_found}. */
final class AdminNotFoundException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    AdminNotFoundException(final String message) {
        super(message);
    }
}
