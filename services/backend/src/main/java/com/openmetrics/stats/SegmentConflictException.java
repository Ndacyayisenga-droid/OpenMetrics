package com.openmetrics.stats;

import java.io.Serial;

/** Saving the segment contradicts the site's segments, for example a name already in use; answered with {@code 409}. */
final class SegmentConflictException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    SegmentConflictException(final String message) {
        super(message);
    }
}
