package com.openmetrics.sites.trackingkeys;

import java.util.Locale;
import java.util.Objects;

/**
 * How precisely ingest stores where a visitor is (docs/ARCHITECTURE.md feature P8, contracts/openapi.yaml
 * {@code LocationPrecision}). The finer fields of a coarser precision stay empty for new events.
 */
public enum LocationPrecision {

    /** Country, region and city. */
    CITY,

    /** Country and region; no city. */
    REGION,

    /** Country only. */
    COUNTRY;

    /**
     * Returns the precision's name in the API and the database, for example {@code city}.
     *
     * @return the lowercase name
     */
    public String apiName() {
        return name().toLowerCase(Locale.ROOT);
    }

    /**
     * Whether the region is stored.
     *
     * @return {@code true} for city and region
     */
    public boolean keepsRegion() {
        return this != COUNTRY;
    }

    /**
     * Whether the city is stored.
     *
     * @return {@code true} for city only
     */
    public boolean keepsCity() {
        return this == CITY;
    }

    /**
     * Returns the precision with an API or database name.
     *
     * @param name the lowercase name, for example {@code country}
     * @return the precision
     * @throws IllegalArgumentException if no precision has this name
     */
    public static LocationPrecision fromApiName(final String name) {
        Objects.requireNonNull(name, "name must not be null");
        for (final LocationPrecision precision : values()) {
            if (precision.apiName().equals(name)) {
                return precision;
            }
        }
        throw new IllegalArgumentException("Unknown location precision: " + name);
    }
}
