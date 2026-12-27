package com.openmetrics.exports;

/** An export cannot be created now: too many are open, or exports are not set up ({@code 409 conflict}). */
class ExportConflictException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    ExportConflictException(final String message) {
        super(message);
    }
}
