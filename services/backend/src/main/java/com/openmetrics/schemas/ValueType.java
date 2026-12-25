package com.openmetrics.schemas;

import java.util.Arrays;
import java.util.Objects;

/** The type of a property's value (contracts/openapi.yaml, {@code PropertyType}); arrays hold one element type. */
enum ValueType {

    STRING("string"),
    INTEGER("integer"),
    DECIMAL("decimal"),
    BOOLEAN("boolean"),
    STRING_ARRAY("string[]"),
    INTEGER_ARRAY("integer[]"),
    DECIMAL_ARRAY("decimal[]"),
    BOOLEAN_ARRAY("boolean[]");

    private final String apiName;

    ValueType(final String apiName) {
        this.apiName = apiName;
    }

    /** The name in the API and the database. */
    String apiName() {
        return apiName;
    }

    /** The type of a single value: the element type of an array, otherwise the type itself. */
    ValueType element() {
        return switch (this) {
            case STRING_ARRAY -> STRING;
            case INTEGER_ARRAY -> INTEGER;
            case DECIMAL_ARRAY -> DECIMAL;
            case BOOLEAN_ARRAY -> BOOLEAN;
            default -> this;
        };
    }

    /**
     * Returns the type with an API name.
     *
     * @param apiName the name, such as {@code string[]}
     * @return the type
     * @throws IllegalArgumentException for an unknown name
     */
    static ValueType fromApiName(final String apiName) {
        Objects.requireNonNull(apiName, "apiName must not be null");
        return Arrays.stream(values()).filter(type -> type.apiName.equals(apiName)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown property type: " + apiName));
    }
}
