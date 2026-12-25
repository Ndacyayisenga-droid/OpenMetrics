package com.openmetrics.schemas;

import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * One property of an event schema version, checked.
 *
 * @param path the flattened path, such as {@code cart.total}
 * @param type the type of its value
 * @param required whether every event must have it
 * @param allowedValues the values it may have, in the order sent: {@link String}s for string types, {@link Long}s for
 *        integer types, {@link java.math.BigDecimal}s for decimal types; {@code null} for any value of its type
 * @param description what it means, or {@code null}
 */
record PropertySpec(String path, ValueType type, boolean required, @Nullable List<Object> allowedValues,
        @Nullable String description) {

    PropertySpec {
        Objects.requireNonNull(path, "path must not be null");
        Objects.requireNonNull(type, "type must not be null");
        allowedValues = allowedValues == null ? null : List.copyOf(allowedValues);
    }
}
