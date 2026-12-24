package com.openmetrics.stats;

import java.io.Serial;

/** The user may read the site but not change its funnels; answered with {@code 403}. */
final class FunnelForbiddenException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    FunnelForbiddenException(final String message) {
        super(message);
    }
}
