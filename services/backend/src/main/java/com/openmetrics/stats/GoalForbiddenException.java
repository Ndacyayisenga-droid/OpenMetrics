package com.openmetrics.stats;

import java.io.Serial;

/** The user may read the site but not change its goals (viewers); answered with {@code 403}. */
final class GoalForbiddenException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    GoalForbiddenException(final String message) {
        super(message);
    }
}
