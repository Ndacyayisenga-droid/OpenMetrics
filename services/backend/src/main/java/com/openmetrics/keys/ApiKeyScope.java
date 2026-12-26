package com.openmetrics.keys;

import java.util.Objects;
import java.util.Optional;

/** What a secret API key may do (contracts/openapi.yaml, {@code ApiKeyScope}; PostgreSQL {@code api_keys.scopes}). */
public enum ApiKeyScope {

    /** Sends events to {@code POST /t/v1/events}. */
    EVENTS_WRITE("events:write"),

    /** Reads the statistics of the organization's sites. */
    STATS_READ("stats:read"),

    /** Reads the event schemas of the organization's sites. */
    SCHEMAS_READ("schemas:read");

    private final String value;

    ApiKeyScope(final String value) {
        this.value = value;
    }

    /**
     * Returns the scope stored and sent as {@code value}.
     *
     * @param value for example {@code events:write}
     * @return the scope, or empty if no scope has this value
     */
    public static Optional<ApiKeyScope> of(final String value) {
        Objects.requireNonNull(value, "value must not be null");
        for (final ApiKeyScope scope : values()) {
            if (scope.value.equals(value)) {
                return Optional.of(scope);
            }
        }
        return Optional.empty();
    }

    /**
     * Returns the value stored in the database and used in the API.
     *
     * @return for example {@code events:write}
     */
    public String value() {
        return value;
    }
}
