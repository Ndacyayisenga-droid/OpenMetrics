package com.openmetrics.stats;

import java.io.Serial;

/** The site has no environment of the requested name; answered with {@code 404 not_found}. */
class EnvironmentNotFoundException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    EnvironmentNotFoundException() {
        super("The site has no environment of that name.");
    }
}
