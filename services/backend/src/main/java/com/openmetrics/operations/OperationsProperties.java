package com.openmetrics.operations;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings of error tracking and the operational alerts, bound from {@code openmetrics.operations} (environment
 * variables {@code OPENMETRICS_OPERATIONS_...}).
 *
 * @param errorTrackingDsn the DSN of the Sentry-compatible project (for example
 *     {@code https://<key>@errors.example.com/<project>}); empty for none, which turns error tracking off
 * @param environment the environment reported with every event, for example {@code production}
 * @param release the version reported with every event, for example the commit SHA; empty for none
 * @param alertInterval how often the alerts are checked; each check covers the time since the previous one
 * @param minTrackingRequests the fewest tracking requests in an interval for which the rates are judged
 * @param unavailableRate the share of tracking requests answered with {@code 503} above which an alert is sent
 * @param rejectionRate the share of received events rejected with a reason code above which an alert is sent
 * @param duplicateRate the share of received events that were retries of stored ones above which an alert is sent
 * @param diskUsage the share of the disk in use above which an alert is sent
 */
@ConfigurationProperties("openmetrics.operations")
public record OperationsProperties(
        @DefaultValue("") String errorTrackingDsn,
        @DefaultValue("development") String environment,
        @DefaultValue("") String release,
        @DefaultValue("5m") Duration alertInterval,
        @DefaultValue("100") long minTrackingRequests,
        @DefaultValue("0.01") double unavailableRate,
        @DefaultValue("0.10") double rejectionRate,
        @DefaultValue("0.05") double duplicateRate,
        @DefaultValue("0.85") double diskUsage) {

    /**
     * Checks the values.
     *
     * @throws IllegalArgumentException if a rate is not between 0 and 1, or the interval is not positive
     */
    public OperationsProperties {
        if (alertInterval.isNegative() || alertInterval.isZero()) {
            throw new IllegalArgumentException("alertInterval must be positive");
        }
        for (final double rate : new double[] {unavailableRate, rejectionRate, duplicateRate, diskUsage}) {
            if (rate < 0 || rate > 1) {
                throw new IllegalArgumentException("rates and the disk usage must be between 0 and 1");
            }
        }
    }
}
