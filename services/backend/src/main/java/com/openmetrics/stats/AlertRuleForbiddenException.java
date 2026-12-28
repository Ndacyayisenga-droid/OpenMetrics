package com.openmetrics.stats;

import java.io.Serial;

/** The user may read the site but not change its alert rules; answered with {@code 403}. */
final class AlertRuleForbiddenException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    AlertRuleForbiddenException(final String message) {
        super(message);
    }
}
