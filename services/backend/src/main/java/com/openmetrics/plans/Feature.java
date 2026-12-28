package com.openmetrics.plans;

import java.util.Objects;

/** A feature a plan may include, with or without a limit ({@code entitlements.feature}). */
public enum Feature {

    /** Billable events in the {@code production} environment per billing period. */
    EVENTS("events"),

    /** Billable events in every other environment per billing period. */
    NON_PRODUCTION_EVENTS("non_production_events"),

    /** Members of an organization. */
    TEAM_MEMBERS("team_members"),

    /** Secret API keys of an organization. */
    API_KEYS("api_keys"),

    /** Shared dashboard links per site. */
    SHARED_LINKS("shared_links"),

    /** Requiring two-factor authentication of every member. */
    REQUIRE_MFA("require_mfa");

    private final String key;

    Feature(final String key) {
        this.key = Objects.requireNonNull(key, "key must not be null");
    }

    /**
     * The feature's name in {@code entitlements.feature}.
     *
     * @return the name
     */
    public String key() {
        return key;
    }
}
