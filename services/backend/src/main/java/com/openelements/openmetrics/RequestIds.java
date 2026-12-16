package com.openelements.openmetrics;

import java.util.Optional;
import org.slf4j.MDC;

/**
 * The identifier of the request being handled: sent in the {@value #HEADER} header of every response, repeated
 * as {@code request_id} in problem details and audit records, and written to the logs, so a support request that
 * quotes it leads to the request's log lines (contracts/reason-codes.md, "Fields").
 *
 * <p>{@link RequestIdFilter} sets it for each request on the thread that handles it.
 */
public final class RequestIds {

    /** The response header that carries the request's identifier. */
    public static final String HEADER = "X-Request-Id";

    /** The key of the identifier in the logging MDC, so log patterns can print it as {@code %X{request_id}}. */
    public static final String MDC_KEY = "request_id";

    private RequestIds() {
    }

    /**
     * Returns the identifier of the request handled on this thread.
     *
     * @return the identifier, or empty outside a request (for example in a scheduled job)
     */
    public static Optional<String> current() {
        return Optional.ofNullable(MDC.get(MDC_KEY));
    }
}
