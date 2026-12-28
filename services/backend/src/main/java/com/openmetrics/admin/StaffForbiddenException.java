package com.openmetrics.admin;

import java.io.Serial;

/** The staff member's role does not allow the operation: answered with {@code 403 forbidden}. */
final class StaffForbiddenException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    StaffForbiddenException() {
        super("Your staff role does not allow this action.");
    }
}
