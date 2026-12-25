package com.openmetrics.sites.trackingkeys;

import java.util.Locale;
import java.util.Objects;

/**
 * What ingest does with an event whose property values look like personal data (docs/ARCHITECTURE.md feature D11,
 * contracts/openapi.yaml {@code PersonalDataGuard}).
 */
public enum PersonalDataGuard {

    /** The event is stored, marked warned, with the warning {@code personal_data_suspected}. */
    WARN,

    /** The event is rejected with {@code personal_data_blocked}. */
    BLOCK;

    /**
     * Returns the guard's name in the API and the database, for example {@code warn}.
     *
     * @return the lowercase name
     */
    public String apiName() {
        return name().toLowerCase(Locale.ROOT);
    }

    /**
     * Returns the guard with an API or database name.
     *
     * @param name the lowercase name, for example {@code block}
     * @return the guard
     * @throws IllegalArgumentException if no guard has this name
     */
    public static PersonalDataGuard fromApiName(final String name) {
        Objects.requireNonNull(name, "name must not be null");
        for (final PersonalDataGuard guard : values()) {
            if (guard.apiName().equals(name)) {
                return guard;
            }
        }
        throw new IllegalArgumentException("Unknown personal-data guard: " + name);
    }
}
