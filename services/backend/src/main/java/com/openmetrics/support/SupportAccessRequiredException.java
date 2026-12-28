package com.openmetrics.support;

import java.io.Serial;

/**
 * No support access grant of the organization covering the site is in force; answered with
 * {@code 403 support_access_required}.
 */
public final class SupportAccessRequiredException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    SupportAccessRequiredException() {
        super("No support access to this site is granted. Ask an owner of the organization to grant it in Settings.");
    }
}
