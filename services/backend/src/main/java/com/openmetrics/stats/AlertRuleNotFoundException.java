package com.openmetrics.stats;

import java.io.Serial;

/** No alert rule with this ID exists for the site; answered with {@code 404}. */
final class AlertRuleNotFoundException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    AlertRuleNotFoundException(final String message) {
        super(message);
    }
}
