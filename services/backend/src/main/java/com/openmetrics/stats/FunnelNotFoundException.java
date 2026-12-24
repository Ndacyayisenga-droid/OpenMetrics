package com.openmetrics.stats;

import java.io.Serial;

/** No funnel with this ID; answered with {@code 404}. */
final class FunnelNotFoundException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    FunnelNotFoundException(final String message) {
        super(message);
    }
}
