package com.openmetrics.privacy;

import java.io.Serial;

/**
 * An organization the account deletion would delete still has a renewing subscription: {@code 409 subscription_active}.
 */
final class SubscriptionRenewsException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    SubscriptionRenewsException(final String message) {
        super(message);
    }
}
