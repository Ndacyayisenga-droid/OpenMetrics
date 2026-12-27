package com.openmetrics.teams;

import java.io.Serial;

/** The caller's role does not allow this change to the team, such as an admin making someone an owner; answered with {@code 403 forbidden}. */
final class TeamForbiddenException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    TeamForbiddenException(final String message) {
        super(message);
    }
}
