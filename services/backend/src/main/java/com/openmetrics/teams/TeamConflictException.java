package com.openmetrics.teams;

import java.io.Serial;

/** The request conflicts with the organization's members or invitations, such as demoting its last owner; answered with {@code 409 conflict}. */
final class TeamConflictException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    TeamConflictException(final String message) {
        super(message);
    }
}
