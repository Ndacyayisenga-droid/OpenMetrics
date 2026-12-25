package com.openmetrics.schemas;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * One version of an event schema, as stored.
 *
 * @param id the version's ID, used in page cursors
 * @param eventName the event name it describes
 * @param version the version number, from 1
 * @param description what the event means, or {@code null}
 * @param properties the properties, sorted by path
 * @param createdAt when this version was created
 */
record StoredEventSchema(UUID id, String eventName, int version, @Nullable String description,
        List<PropertySpec> properties, Instant createdAt) {

    StoredEventSchema {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(eventName, "eventName must not be null");
        properties = List.copyOf(properties);
        Objects.requireNonNull(createdAt, "createdAt must not be null");
    }
}
