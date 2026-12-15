package com.openelements.openmetrics.sites;

import java.io.Serial;

/**
 * The site does not exist, is being deleted, or belongs to an organization the user is not a member of; answered
 * with {@code 404 not_found}, so sites of others cannot be discovered.
 */
final class SiteNotFoundException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    SiteNotFoundException(final String message) {
        super(message);
    }
}
