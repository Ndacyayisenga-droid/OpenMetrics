package com.openmetrics.stats;

import java.io.Serial;

/** No saved segment with this ID exists for the site; answered with {@code 404}. */
final class SegmentNotFoundException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    SegmentNotFoundException(final String message) {
        super(message);
    }
}
