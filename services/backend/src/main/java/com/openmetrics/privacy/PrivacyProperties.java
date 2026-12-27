package com.openmetrics.privacy;

import java.time.Duration;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings of the deletion lifecycle, bound from {@code openmetrics.privacy}. The job intervals under the same prefix
 * are read by the jobs' {@code @Scheduled} annotations.
 *
 * @param accountDeletionGracePeriod how long an account deletion waits before its sites are deleted; until then
 *     support can cancel it
 * @param deletionCriteriaRetention how long the property value of a completed data deletion is kept: longer than the
 *     backup retention, so a restore can apply the deletion again; then it is cleared, as it may be personal data
 * @param environmentDeletionCutoff how long after an environment is deleted its events are still deleted: longer
 *     than ingest keeps a tracking key in memory ({@code openmetrics.ingest.key-cache-ttl}), so events sent with a
 *     cached key are deleted too
 */
@ConfigurationProperties("openmetrics.privacy")
public record PrivacyProperties(@DefaultValue("24h") Duration accountDeletionGracePeriod,
        @DefaultValue("35d") Duration deletionCriteriaRetention,
        @DefaultValue("5m") Duration environmentDeletionCutoff) {

    /**
     * Creates the settings.
     *
     * @param accountDeletionGracePeriod the grace period of an account deletion; not negative
     * @param deletionCriteriaRetention how long a completed data deletion keeps its property value; positive
     * @param environmentDeletionCutoff how long after an environment's deletion its events are deleted; not negative
     */
    @ConstructorBinding
    public PrivacyProperties {
        Objects.requireNonNull(accountDeletionGracePeriod, "accountDeletionGracePeriod must not be null");
        Objects.requireNonNull(deletionCriteriaRetention, "deletionCriteriaRetention must not be null");
        if (accountDeletionGracePeriod.isNegative()) {
            throw new IllegalArgumentException("accountDeletionGracePeriod must not be negative");
        }
        Objects.requireNonNull(environmentDeletionCutoff, "environmentDeletionCutoff must not be null");
        if (deletionCriteriaRetention.isNegative() || deletionCriteriaRetention.isZero()) {
            throw new IllegalArgumentException("deletionCriteriaRetention must be positive");
        }
        if (environmentDeletionCutoff.isNegative()) {
            throw new IllegalArgumentException("environmentDeletionCutoff must not be negative");
        }
    }

    /**
     * Creates the settings with the defaults of data deletions.
     *
     * @param accountDeletionGracePeriod the grace period of an account deletion; not negative
     */
    public PrivacyProperties(final Duration accountDeletionGracePeriod) {
        this(accountDeletionGracePeriod, Duration.ofDays(35), Duration.ofMinutes(5));
    }
}
