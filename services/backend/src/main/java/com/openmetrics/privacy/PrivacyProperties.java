package com.openmetrics.privacy;

import java.time.Duration;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings of the deletion lifecycle, bound from {@code openmetrics.privacy}. The job intervals under the same prefix
 * are read by the jobs' {@code @Scheduled} annotations.
 *
 * @param accountDeletionGracePeriod how long an account deletion waits before its sites are deleted; until then
 *     support can cancel it
 */
@ConfigurationProperties("openmetrics.privacy")
public record PrivacyProperties(@DefaultValue("24h") Duration accountDeletionGracePeriod) {

    /**
     * Creates the settings.
     *
     * @param accountDeletionGracePeriod the grace period of an account deletion; not negative
     */
    public PrivacyProperties {
        Objects.requireNonNull(accountDeletionGracePeriod, "accountDeletionGracePeriod must not be null");
        if (accountDeletionGracePeriod.isNegative()) {
            throw new IllegalArgumentException("accountDeletionGracePeriod must not be negative");
        }
    }
}
