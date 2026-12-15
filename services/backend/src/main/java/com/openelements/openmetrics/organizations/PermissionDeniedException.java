package com.openelements.openmetrics.organizations;

import java.io.Serial;

/** The user is a member of the organization, but their role does not allow the action; answered with {@code 403}. */
public final class PermissionDeniedException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    PermissionDeniedException() {
        super("Your role in this organization does not allow this action.");
    }
}
