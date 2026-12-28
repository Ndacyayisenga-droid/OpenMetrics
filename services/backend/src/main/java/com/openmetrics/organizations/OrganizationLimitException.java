package com.openmetrics.organizations;

/** A user owns the most organizations they may; answered with {@code 409 conflict}. */
class OrganizationLimitException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    OrganizationLimitException(final String message) {
        super(message);
    }
}
