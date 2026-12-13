package com.openelements.openmetrics;

import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Backend settings bound from the {@code openmetrics} configuration namespace.
 *
 * @param role the role this instance runs in; {@link Role#ALL} when not configured
 */
@ConfigurationProperties("openmetrics")
public record OpenMetricsProperties(@DefaultValue("all") Role role) {

    /** The property that selects the {@link Role}. */
    public static final String ROLE_PROPERTY = "openmetrics.role";

    /**
     * Creates the settings.
     *
     * @param role the role this instance runs in
     */
    public OpenMetricsProperties {
        Objects.requireNonNull(role, "role must not be null");
    }
}
