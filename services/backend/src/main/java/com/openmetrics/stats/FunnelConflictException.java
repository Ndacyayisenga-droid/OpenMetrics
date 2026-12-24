package com.openmetrics.stats;

import java.io.Serial;

/** Saving the funnel contradicts the site's funnels, for example a name already in use or a 21st funnel; answered with {@code 409}. */
final class FunnelConflictException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    FunnelConflictException(final String message) {
        super(message);
    }
}
