package com.openmetrics.mail;

import java.io.Serial;

/** The request did not carry the email webhook's token; answered with {@code 401 unauthenticated}. */
final class EmailWebhookTokenException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    EmailWebhookTokenException() {
        super("The X-Webhook-Token header is missing or wrong.");
    }
}
