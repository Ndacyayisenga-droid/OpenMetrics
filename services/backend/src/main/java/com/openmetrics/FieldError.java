package com.openmetrics;

import java.util.Objects;

/**
 * One invalid field of a {@code validation_failed} response: an entry of its {@code errors} array
 * (contracts/reason-codes.md).
 *
 * @param pointer the field: a JSON pointer into the body (for example {@code /timezone}) or {@code #/query/<name>}
 * @param code the field-level reason code, for example {@link #INVALID_FORMAT}
 * @param detail an explanation for the user; never contains personal data
 */
public record FieldError(String pointer, String code, String detail) {

    /** The field has an invalid format. */
    public static final String INVALID_FORMAT = "invalid_format";

    /** The request body has a member the API does not know, for example a misspelt name. */
    public static final String UNKNOWN_MEMBER = "unknown_member";

    /**
     * Creates a field error.
     *
     * @param pointer the field
     * @param code the reason code
     * @param detail the explanation
     */
    public FieldError {
        Objects.requireNonNull(pointer, "pointer must not be null");
        Objects.requireNonNull(code, "code must not be null");
        Objects.requireNonNull(detail, "detail must not be null");
    }
}
