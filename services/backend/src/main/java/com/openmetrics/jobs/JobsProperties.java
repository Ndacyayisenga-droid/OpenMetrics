package com.openmetrics.jobs;

import java.time.Duration;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings of the job runner, bound from {@code openmetrics.jobs}.
 *
 * @param pollInterval how long the worker waits between two looks for due jobs when it found none
 * @param concurrency how many jobs one worker instance runs at once
 * @param lease how long a claim on a running job lasts unless the worker renews it; a job whose instance stopped is
 *     claimed again after this
 * @param retryDelay the wait before the first retry; it doubles with every further attempt, with jitter
 * @param maxRetryDelay the longest wait before a retry
 * @param maxAttempts how often a job runs before it fails, unless its request says otherwise
 * @param retention how long finished jobs are kept
 */
@ConfigurationProperties("openmetrics.jobs")
public record JobsProperties(
        @DefaultValue("1s") Duration pollInterval,
        @DefaultValue("4") int concurrency,
        @DefaultValue("5m") Duration lease,
        @DefaultValue("30s") Duration retryDelay,
        @DefaultValue("1h") Duration maxRetryDelay,
        @DefaultValue("5") int maxAttempts,
        @DefaultValue("30d") Duration retention) {

    /**
     * Creates the settings.
     *
     * @param pollInterval positive
     * @param concurrency between 1 and 64
     * @param lease at least one second
     * @param retryDelay positive
     * @param maxRetryDelay at least {@code retryDelay}
     * @param maxAttempts between 1 and 100
     * @param retention positive
     */
    public JobsProperties {
        positive(pollInterval, "pollInterval");
        positive(retryDelay, "retryDelay");
        positive(retention, "retention");
        Objects.requireNonNull(lease, "lease must not be null");
        Objects.requireNonNull(maxRetryDelay, "maxRetryDelay must not be null");
        if (concurrency < 1 || concurrency > 64) {
            throw new IllegalArgumentException("concurrency must be between 1 and 64");
        }
        if (lease.compareTo(Duration.ofSeconds(1)) < 0) {
            throw new IllegalArgumentException("lease must be at least one second");
        }
        if (maxRetryDelay.compareTo(retryDelay) < 0) {
            throw new IllegalArgumentException("maxRetryDelay must not be shorter than retryDelay");
        }
        if (maxAttempts < 1 || maxAttempts > 100) {
            throw new IllegalArgumentException("maxAttempts must be between 1 and 100");
        }
    }

    private static void positive(final Duration duration, final String name) {
        Objects.requireNonNull(duration, name + " must not be null");
        if (duration.isNegative() || duration.isZero()) {
            throw new IllegalArgumentException(name + " must be positive");
        }
    }
}
