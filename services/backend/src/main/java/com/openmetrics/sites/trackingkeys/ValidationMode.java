package com.openmetrics.sites.trackingkeys;

import java.util.Locale;
import java.util.Objects;

/**
 * How ingest checks an environment's events against the site's event schemas (docs/ARCHITECTURE.md feature D3,
 * contracts/openapi.yaml {@code ValidationMode}).
 */
public enum ValidationMode {

    /** Events are not checked. */
    OFF,

    /** An event that breaks its schema is stored, marked warned and reported with {@code schema_warning}. */
    WARN,

    /** An event that breaks its schema, or has none, is rejected. */
    ENFORCE;

    /**
     * Returns the mode's name in the API and the database, for example {@code enforce}.
     *
     * @return the lowercase name
     */
    public String apiName() {
        return name().toLowerCase(Locale.ROOT);
    }

    /**
     * Returns the mode with an API or database name.
     *
     * @param name the lowercase name, for example {@code warn}
     * @return the mode
     * @throws IllegalArgumentException if no mode has this name
     */
    public static ValidationMode fromApiName(final String name) {
        Objects.requireNonNull(name, "name must not be null");
        for (final ValidationMode mode : values()) {
            if (mode.apiName().equals(name)) {
                return mode;
            }
        }
        throw new IllegalArgumentException("Unknown validation mode: " + name);
    }
}
