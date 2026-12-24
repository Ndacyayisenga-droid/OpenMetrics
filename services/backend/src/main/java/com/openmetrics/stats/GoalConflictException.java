package com.openmetrics.stats;

import java.io.Serial;

/**
 * Saving the goal contradicts the site's goals, for example a name already in use or a 21st goal; answered with
 * {@code 409}.
 */
final class GoalConflictException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    GoalConflictException(final String message) {
        super(message);
    }
}
