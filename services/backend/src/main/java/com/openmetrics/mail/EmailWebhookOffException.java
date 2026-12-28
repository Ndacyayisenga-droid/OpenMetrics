package com.openmetrics.mail;

import java.io.Serial;

/** The email provider's webhook is not configured; answered with {@code 404 not_found}. */
final class EmailWebhookOffException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    EmailWebhookOffException() {
        super("The email webhook is not configured.");
    }
}
