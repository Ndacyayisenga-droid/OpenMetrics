package com.openmetrics.schemas.lookup;

import java.util.List;
import java.util.Objects;

/**
 * One version of an event schema, as the rules an event is checked against.
 *
 * @param version the schema version
 * @param properties the declared properties, sorted by path
 */
public record SchemaRules(int version, List<PropertyRule> properties) {

    /**
     * Creates the rules.
     *
     * @param version the version
     * @param properties the properties
     */
    public SchemaRules {
        properties = List.copyOf(Objects.requireNonNull(properties, "properties must not be null"));
    }
}
