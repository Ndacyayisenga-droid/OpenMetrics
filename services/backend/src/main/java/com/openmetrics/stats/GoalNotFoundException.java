package com.openmetrics.stats;

import java.io.Serial;

/** No goal with this ID exists for the site; answered with {@code 404}. */
final class GoalNotFoundException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    GoalNotFoundException(final String message) {
        super(message);
    }
}
