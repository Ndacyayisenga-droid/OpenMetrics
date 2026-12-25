package com.openmetrics.sites.trackingkeys;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * What a working tracking key stands for: the site and environment its events belong to, and what ingest checks them
 * against. The environment always comes from the key, never from the client.
 *
 * @param organizationId the site's organization
 * @param siteId the site
 * @param environmentId the environment
 * @param environment the environment's name, for example {@code production}
 * @param hostnames the hostnames browser events may come from (lowercase)
 * @param timezone the site's IANA timezone, for the events' local date
 * @param validationMode how the environment's events are checked against the site's event schemas
 * @param personalDataGuard what happens to events whose property values look like personal data
 */
public record ResolvedTrackingKey(UUID organizationId, UUID siteId, UUID environmentId, String environment,
        Set<String> hostnames, String timezone, ValidationMode validationMode, PersonalDataGuard personalDataGuard) {

    /**
     * Creates a resolved key.
     *
     * @param organizationId the organization
     * @param siteId the site
     * @param environmentId the environment
     * @param environment the environment's name
     * @param hostnames the allowed hostnames
     * @param timezone the timezone
     * @param validationMode the environment's validation mode
     * @param personalDataGuard the site's personal-data guard
     */
    public ResolvedTrackingKey {
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        Objects.requireNonNull(siteId, "siteId must not be null");
        Objects.requireNonNull(environmentId, "environmentId must not be null");
        Objects.requireNonNull(environment, "environment must not be null");
        hostnames = Set.copyOf(Objects.requireNonNull(hostnames, "hostnames must not be null"));
        Objects.requireNonNull(timezone, "timezone must not be null");
        Objects.requireNonNull(validationMode, "validationMode must not be null");
        Objects.requireNonNull(personalDataGuard, "personalDataGuard must not be null");
    }
}
