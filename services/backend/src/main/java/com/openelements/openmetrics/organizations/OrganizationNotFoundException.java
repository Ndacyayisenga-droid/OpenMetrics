package com.openelements.openmetrics.organizations;

import java.io.Serial;

/**
 * The organization does not exist, or the user is not a member of it; answered with {@code 404 not_found}, so
 * organizations of others cannot be discovered.
 */
public final class OrganizationNotFoundException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    OrganizationNotFoundException() {
        super("No organization with this ID.");
    }
}
