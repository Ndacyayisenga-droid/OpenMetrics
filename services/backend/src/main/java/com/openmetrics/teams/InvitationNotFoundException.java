package com.openmetrics.teams;

import java.io.Serial;

/** The invitation is unknown, of another organization, expired, revoked or accepted; answered with {@code 404 not_found}. */
final class InvitationNotFoundException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    InvitationNotFoundException(final String message) {
        super(message);
    }
}
