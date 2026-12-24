package com.openmetrics.stats;

import java.io.Serial;

/** A viewer tried to delete a segment another member saved; answered with {@code 403}. */
final class SegmentNotDeletableException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    SegmentNotDeletableException(final String message) {
        super(message);
    }
}
