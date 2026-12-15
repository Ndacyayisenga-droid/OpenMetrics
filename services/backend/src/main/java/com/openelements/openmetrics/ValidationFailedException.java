package com.openelements.openmetrics;

import java.io.Serial;
import java.util.List;

/**
 * A request whose fields are syntactically valid but break a rule the contract's schema cannot express, for example
 * an unknown timezone; answered with {@code 422 validation_failed} and an {@code errors} array.
 */
public final class ValidationFailedException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    private final transient List<FieldError> errors;

    /**
     * Creates the exception.
     *
     * @param errors the invalid fields; at least one
     */
    public ValidationFailedException(final FieldError... errors) {
        super(errors.length == 1 ? "1 field is invalid." : errors.length + " fields are invalid.");
        if (errors.length == 0) {
            throw new IllegalArgumentException("errors must not be empty");
        }
        this.errors = List.of(errors);
    }

    /**
     * Returns the invalid fields.
     *
     * @return the fields, in the order found
     */
    public List<FieldError> errors() {
        return errors;
    }
}
