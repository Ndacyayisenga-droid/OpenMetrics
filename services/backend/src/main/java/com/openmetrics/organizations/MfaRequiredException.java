package com.openmetrics.organizations;

import java.io.Serial;

/**
 * The organization requires two-factor authentication and the user has no second factor; answered with
 * {@code 403 mfa_required}.
 */
public class MfaRequiredException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    /** Creates the exception with the message shown to the user. */
    public MfaRequiredException() {
        super("This organization requires two-factor authentication. Set it up on your account page, then try again.");
    }
}
