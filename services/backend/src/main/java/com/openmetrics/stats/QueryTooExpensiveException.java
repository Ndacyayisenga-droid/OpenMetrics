package com.openmetrics.stats;

import java.io.Serial;

/**
 * A stats query went over a limit of {@link StatsProperties} (time, rows read or memory); answered with
 * {@code 422 query_too_expensive}.
 */
class QueryTooExpensiveException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    QueryTooExpensiveException(final Throwable cause) {
        super("Narrow the date range.", cause);
    }
}
