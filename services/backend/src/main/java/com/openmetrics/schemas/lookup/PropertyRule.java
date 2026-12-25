package com.openmetrics.schemas.lookup;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * What an event schema declares about one property.
 *
 * @param path the property's dotted path, for example {@code cart.coupon}
 * @param type the declared type: {@code string}, {@code integer}, {@code decimal}, {@code boolean}, or one of them
 *     followed by {@code []} for an array
 * @param required whether every event must send the property
 * @param allowedValues the values the property (or each element of an array) may take, numbers written as by
 *     {@link #canonical(BigDecimal)}; {@code null} if any value of the type is allowed
 */
public record PropertyRule(String path, String type, boolean required, @Nullable Set<String> allowedValues) {

    /**
     * Creates a rule.
     *
     * @param path the path
     * @param type the type
     * @param required whether it is required
     * @param allowedValues the allowed values, or {@code null}
     */
    public PropertyRule {
        Objects.requireNonNull(path, "path must not be null");
        Objects.requireNonNull(type, "type must not be null");
        allowedValues = allowedValues == null ? null : Set.copyOf(allowedValues);
    }

    /**
     * Writes a number the way {@link #allowedValues()} holds numbers, so that {@code 2}, {@code 2.0} and {@code 2E0}
     * are the same value.
     *
     * @param number the number
     * @return the number without trailing zeros, in plain notation
     */
    public static String canonical(final BigDecimal number) {
        Objects.requireNonNull(number, "number must not be null");
        return number.signum() == 0 ? "0" : number.stripTrailingZeros().toPlainString();
    }
}
