package com.openmetrics.organizations;

import java.io.Serial;

/**
 * The user has not accepted the current version of the terms of service; answered with
 * {@code 403 terms_not_accepted}.
 */
public class TermsNotAcceptedException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    /** Creates the exception with the message shown to the user. */
    public TermsNotAcceptedException() {
        super("Accept the current terms of service in the dashboard, then try again.");
    }
}
