package com.openmetrics.operations;

import java.util.Map;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.actuate.endpoint.annotation.Endpoint;
import org.springframework.boot.actuate.endpoint.annotation.WriteOperation;
import org.springframework.stereotype.Component;

/**
 * {@code POST /actuator/errortracking} logs a test error with an exception, which error tracking reports: the check
 * that errors arrive, and arrive without IP addresses or headers (docs/operations.md, "Error tracking"). Like every
 * actuator endpoint it is reachable only on the Docker network; Caddy does not route {@code /actuator}.
 */
@Component
@Endpoint(id = "errortracking")
class ErrorTrackingEndpoint {

    private static final Logger LOG = LoggerFactory.getLogger(ErrorTrackingEndpoint.class);

    private final ErrorReporter reporter;

    ErrorTrackingEndpoint(final ErrorReporter reporter) {
        this.reporter = Objects.requireNonNull(reporter, "reporter must not be null");
    }

    /**
     * Logs the test error.
     *
     * @return whether it is sent: {@code enabled} is false without a DSN
     */
    @WriteOperation
    public Map<String, Object> test() {
        LOG.error("Error tracking test", new IllegalStateException("This is a test exception from /actuator/errortracking"));
        return Map.of("enabled", reporter.enabled());
    }
}
