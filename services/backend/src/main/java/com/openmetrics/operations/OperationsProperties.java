package com.openmetrics.operations;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings of error tracking, bound from {@code openmetrics.operations} (environment variables
 * {@code OPENMETRICS_OPERATIONS_...}). The operational alerts are Prometheus rules (deploy/monitoring/alerts.yml).
 *
 * @param errorTrackingDsn the DSN of the Sentry-compatible project (for example
 *     {@code https://<key>@errors.example.com/<project>}); empty for none, which turns error tracking off
 * @param environment the environment reported with every event, for example {@code production}
 * @param release the version reported with every event, for example the commit SHA; empty for none
 */
@ConfigurationProperties("openmetrics.operations")
public record OperationsProperties(
        @DefaultValue("") String errorTrackingDsn,
        @DefaultValue("development") String environment,
        @DefaultValue("") String release) {
}
