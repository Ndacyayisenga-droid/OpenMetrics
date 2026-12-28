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
 * @param exclusions the site's excluded paths and IP ranges, compiled
 * @param respectDnt whether the site drops requests with the {@code DNT: 1} or {@code Sec-GPC: 1} header
 * @param locationPrecision how precisely the site stores visitors' locations
 * @param suspended whether staff suspended the event collection of the site, or of its whole organization, for abuse
 *     (table {@code suspensions}); ingest refuses its events with {@code 403 ingest_suspended}
 */
public record ResolvedTrackingKey(UUID organizationId, UUID siteId, UUID environmentId, String environment,
        Set<String> hostnames, String timezone, ValidationMode validationMode, PersonalDataGuard personalDataGuard,
        Exclusions.Matcher exclusions, boolean respectDnt, LocationPrecision locationPrecision, boolean suspended) {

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
     * @param exclusions the site's exclusions
     * @param respectDnt whether the site honours Do-Not-Track and Global Privacy Control
     * @param locationPrecision the site's location precision
     * @param suspended whether the site's event collection is suspended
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
        Objects.requireNonNull(exclusions, "exclusions must not be null");
        Objects.requireNonNull(locationPrecision, "locationPrecision must not be null");
    }

    /**
     * Creates a resolved key of a site whose event collection is not suspended.
     *
     * @param organizationId the organization
     * @param siteId the site
     * @param environmentId the environment
     * @param environment the environment's name
     * @param hostnames the allowed hostnames
     * @param timezone the timezone
     * @param validationMode the environment's validation mode
     * @param personalDataGuard the site's personal-data guard
     * @param exclusions the site's exclusions
     * @param respectDnt whether the site honours Do-Not-Track and Global Privacy Control
     * @param locationPrecision the site's location precision
     */
    public ResolvedTrackingKey(final UUID organizationId, final UUID siteId, final UUID environmentId,
            final String environment, final Set<String> hostnames, final String timezone,
            final ValidationMode validationMode, final PersonalDataGuard personalDataGuard,
            final Exclusions.Matcher exclusions, final boolean respectDnt, final LocationPrecision locationPrecision) {
        this(organizationId, siteId, environmentId, environment, hostnames, timezone, validationMode,
                personalDataGuard, exclusions, respectDnt, locationPrecision, false);
    }

    /**
     * Creates a resolved key of a site with the default privacy settings: no exclusions, Do-Not-Track not honoured,
     * locations stored down to the city.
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
    public ResolvedTrackingKey(final UUID organizationId, final UUID siteId, final UUID environmentId,
            final String environment, final Set<String> hostnames, final String timezone,
            final ValidationMode validationMode, final PersonalDataGuard personalDataGuard) {
        this(organizationId, siteId, environmentId, environment, hostnames, timezone, validationMode,
                personalDataGuard, Exclusions.NONE.matcher(), false, LocationPrecision.CITY, false);
    }
}
