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
 */
@ConfigurationProperties("openmetrics.privacy")
public record PrivacyProperties(@DefaultValue("24h") Duration accountDeletionGracePeriod,
        @DefaultValue("35d") Duration deletionCriteriaRetention) {

    /**
     * Creates the settings.
     *
     * @param accountDeletionGracePeriod the grace period of an account deletion; not negative
     * @param deletionCriteriaRetention how long a completed data deletion keeps its property value; positive
     */
    @ConstructorBinding
    public PrivacyProperties {
        Objects.requireNonNull(accountDeletionGracePeriod, "accountDeletionGracePeriod must not be null");
        Objects.requireNonNull(deletionCriteriaRetention, "deletionCriteriaRetention must not be null");
        if (accountDeletionGracePeriod.isNegative()) {
            throw new IllegalArgumentException("accountDeletionGracePeriod must not be negative");
        }
        if (deletionCriteriaRetention.isNegative() || deletionCriteriaRetention.isZero()) {
            throw new IllegalArgumentException("deletionCriteriaRetention must be positive");
        }
    }

    /**
     * Creates the settings with the default retention of data deletion criteria.
     *
     * @param accountDeletionGracePeriod the grace period of an account deletion; not negative
     */
    public PrivacyProperties(final Duration accountDeletionGracePeriod) {
        this(accountDeletionGracePeriod, Duration.ofDays(35));
    }
}
