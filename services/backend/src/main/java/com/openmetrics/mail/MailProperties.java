package com.openmetrics.mail;

import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings of the Mail module, bound from {@code openmetrics.mail}. The SMTP server and its credentials are Spring
 * Boot's {@code spring.mail.*} settings, set in the environment ({@code SPRING_MAIL_HOST}, {@code SPRING_MAIL_PORT},
 * {@code SPRING_MAIL_USERNAME}, {@code SPRING_MAIL_PASSWORD}).
 *
 * @param from the sender, for example {@code Open Metrics <no-reply@example.com>}; its domain needs SPF, DKIM and
 *     DMARC (docs/production.md, "Email")
 * @param replyTo where replies go, or {@code null} for the sender
 * @param maxAttempts how often a delivery is tried before its job fails
 * @param testTo an address that gets a test email at startup, to check the SMTP settings; {@code null} for none
 * @param webhookToken the token the email provider's webhook sends in {@code X-Webhook-Token}
 *     ({@code receiveEmailEvent}); {@code null} turns the webhook off
 */
@ConfigurationProperties("openmetrics.mail")
public record MailProperties(
        @DefaultValue("Open Metrics <no-reply@localhost>") String from,
        @Nullable String replyTo,
        @DefaultValue("8") int maxAttempts,
        @Nullable String testTo,
        @Nullable String webhookToken) {

    /**
     * Creates the settings.
     *
     * @param from not blank
     * @param replyTo an address or {@code null}
     * @param maxAttempts between 1 and 100
     * @param testTo an address or {@code null}
     * @param webhookToken at least 16 characters, or {@code null}
     */
    public MailProperties {
        Objects.requireNonNull(from, "from must not be null");
        if (from.isBlank()) {
            throw new IllegalArgumentException("openmetrics.mail.from must not be blank");
        }
        if (maxAttempts < 1 || maxAttempts > 100) {
            throw new IllegalArgumentException("openmetrics.mail.max-attempts must be between 1 and 100");
        }
        replyTo = replyTo == null || replyTo.isBlank() ? null : replyTo.strip();
        testTo = testTo == null || testTo.isBlank() ? null : testTo.strip();
        webhookToken = webhookToken == null || webhookToken.isBlank() ? null : webhookToken.strip();
        if (webhookToken != null && webhookToken.length() < 16) {
            throw new IllegalArgumentException("openmetrics.mail.webhook-token must have at least 16 characters");
        }
    }

    @Override
    public String toString() {
        return "MailProperties[from=" + from + ", replyTo=" + replyTo + ", maxAttempts=" + maxAttempts + ", testTo="
                + (testTo == null ? null : "[set]") + ", webhookToken=" + (webhookToken == null ? null : "[set]") + "]";
    }
}
