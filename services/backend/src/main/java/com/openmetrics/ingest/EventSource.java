package com.openmetrics.ingest;

import com.openmetrics.sites.trackingkeys.ResolvedTrackingKey;
import java.util.Objects;
import java.util.UUID;

/**
 * Where the events of one tracking request belong, taken from its tracking key, never from the client
 * (docs/ARCHITECTURE.md, section 7.1): the client cannot choose the site or the environment.
 *
 * @param organizationId the site's organization
 * @param siteId the site
 * @param environmentId the environment
 * @param environment the environment's name, for example {@code production}
 * @param timezone the site's IANA timezone, for the events' local date
 */
record EventSource(UUID organizationId, UUID siteId, UUID environmentId, String environment, String timezone) {

    EventSource {
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        Objects.requireNonNull(siteId, "siteId must not be null");
        Objects.requireNonNull(environmentId, "environmentId must not be null");
        Objects.requireNonNull(environment, "environment must not be null");
        Objects.requireNonNull(timezone, "timezone must not be null");
    }

    /**
     * Returns the source of the events sent with a tracking key.
     *
     * @param key the resolved key
     * @return the key's site and environment
     */
    static EventSource of(final ResolvedTrackingKey key) {
        Objects.requireNonNull(key, "key must not be null");
        return new EventSource(key.organizationId(), key.siteId(), key.environmentId(), key.environment(),
                key.timezone());
    }
}
