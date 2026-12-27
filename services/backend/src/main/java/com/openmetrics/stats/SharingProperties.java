package com.openmetrics.stats;

import java.time.Duration;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings of shared dashboard links (feature A19), bound from {@code openmetrics.sharing}. The limits are per process
 * and per link: the web app calls the public operations from its server, so the client address is the web app's.
 *
 * @param viewsPerWindow how many times a link's numbers may be read per {@code window}
 * @param passwordAttempts how many password checks a link allows per {@code window}, right or wrong
 * @param window the length of a rate-limit window
 * @param grantValidity how long the grant of a correct password works
 * @param maxEntries how many links the limits keep counts for at a time
 */
@ConfigurationProperties("openmetrics.sharing")
public record SharingProperties(
        @DefaultValue("120") int viewsPerWindow,
        @DefaultValue("10") int passwordAttempts,
        @DefaultValue("10m") Duration window,
        @DefaultValue("12h") Duration grantValidity,
        @DefaultValue("10000") int maxEntries) {

    /**
     * Creates the settings.
     *
     * @param viewsPerWindow positive
     * @param passwordAttempts positive
     * @param window positive
     * @param grantValidity positive
     * @param maxEntries positive
     */
    public SharingProperties {
        Objects.requireNonNull(window, "window must not be null");
        Objects.requireNonNull(grantValidity, "grantValidity must not be null");
        if (viewsPerWindow < 1 || passwordAttempts < 1 || maxEntries < 1) {
            throw new IllegalArgumentException("openmetrics.sharing limits must be positive");
        }
        if (window.isNegative() || window.isZero() || grantValidity.isNegative() || grantValidity.isZero()) {
            throw new IllegalArgumentException("openmetrics.sharing durations must be positive");
        }
    }
}
