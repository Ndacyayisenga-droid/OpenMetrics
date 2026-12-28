package com.openmetrics.organizations;

import java.io.Serial;

/** Two-factor authentication cannot be required now; answered with {@code 409 conflict}. */
class MfaRequirementConflictException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    MfaRequirementConflictException(final String message) {
        super(message);
    }
}
