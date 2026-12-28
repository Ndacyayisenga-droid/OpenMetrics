package com.openmetrics.stats;

import java.io.Serial;

/** The site has as many alert rules as it may have; answered with {@code 409}. */
final class AlertRuleConflictException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    AlertRuleConflictException(final String message) {
        super(message);
    }
}
