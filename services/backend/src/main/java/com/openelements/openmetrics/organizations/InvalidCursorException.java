package com.openelements.openmetrics.organizations;

import java.io.Serial;

/** A {@code cursor} query parameter that is malformed, expired or not one of the caller's; answered with {@code 422}. */
final class InvalidCursorException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    InvalidCursorException() {
        super("The cursor is unknown or expired. Start again from the first page.");
    }
}
