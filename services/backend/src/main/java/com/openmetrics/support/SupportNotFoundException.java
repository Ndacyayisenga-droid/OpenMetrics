package com.openmetrics.support;

import java.io.Serial;

/** A grant, suspension or site does not exist in the organization; answered with {@code 404 not_found}. */
public final class SupportNotFoundException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    SupportNotFoundException(final String message) {
        super(message);
    }
}
