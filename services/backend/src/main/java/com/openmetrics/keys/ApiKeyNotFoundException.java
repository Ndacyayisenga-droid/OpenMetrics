package com.openmetrics.keys;

import java.io.Serial;

/**
 * The API key does not exist, is revoked, or belongs to another organization; answered with {@code 404 not_found}.
 */
final class ApiKeyNotFoundException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    ApiKeyNotFoundException() {
        super("The organization has no such API key.");
    }
}
