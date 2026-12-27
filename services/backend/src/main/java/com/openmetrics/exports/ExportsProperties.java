package com.openmetrics.exports;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings of the Exports module, bound from {@code openmetrics.exports}.
 *
 * @param linkValidity how long a download link works, at most 7 days (the most S3 allows)
 * @param retention how long a file is kept after it is ready
 * @param maxRows the most rows of one export; a larger one fails with {@code too_large}
 * @param maxOpenPerOrganization how many exports of an organization may be queued or running at once
 * @param cleanupInterval how often expired files are deleted
 * @param scheduleInterval how often due schedules are looked for
 */
@ConfigurationProperties("openmetrics.exports")
public record ExportsProperties(
        @DefaultValue("24h") Duration linkValidity,
        @DefaultValue("7d") Duration retention,
        @DefaultValue("50000000") long maxRows,
        @DefaultValue("2") int maxOpenPerOrganization,
        @DefaultValue("1h") Duration cleanupInterval,
        @DefaultValue("5m") Duration scheduleInterval) {

    /**
     * Checks the settings.
     *
     * @param linkValidity between 1 minute and 7 days
     * @param retention at least 1 hour
     * @param maxRows at least 1
     * @param maxOpenPerOrganization at least 1
     * @param cleanupInterval positive
     * @param scheduleInterval positive
     */
    public ExportsProperties {
        if (linkValidity.compareTo(Duration.ofMinutes(1)) < 0 || linkValidity.compareTo(Duration.ofDays(7)) > 0) {
            throw new IllegalArgumentException("openmetrics.exports.link-validity must be between 1 minute and 7 days");
        }
        if (retention.compareTo(Duration.ofHours(1)) < 0) {
            throw new IllegalArgumentException("openmetrics.exports.retention must be at least 1 hour");
        }
        if (maxRows < 1 || maxOpenPerOrganization < 1) {
            throw new IllegalArgumentException("openmetrics.exports.max-rows and max-open-per-organization must be "
                    + "positive");
        }
        if (cleanupInterval.isNegative() || cleanupInterval.isZero() || scheduleInterval.isNegative()
                || scheduleInterval.isZero()) {
            throw new IllegalArgumentException("openmetrics.exports.cleanup-interval and schedule-interval must be positive");
        }
    }
}
