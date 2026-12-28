package com.openmetrics.mail;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.api.EmailApi;
import com.openmetrics.api.model.EmailEventReceived;
import com.openmetrics.api.model.EmailProviderEvent;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Objects;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/**
 * The email provider's webhook ({@code receiveEmailEvent}): a hard bounce, an invalid address, a block or a spam
 * complaint suppresses the address ({@link EmailSuppressions}). The webhook is off ({@code 404}) until
 * {@code openmetrics.mail.webhook-token} is set, and a request without that token in {@code X-Webhook-Token} answers
 * {@code 401}. Logs name the event, never the address.
 */
@RestController
@OnlyInRoles(Role.APP)
class EmailEventsController implements EmailApi {

    private static final Logger LOG = LoggerFactory.getLogger(EmailEventsController.class);

    private final EmailSuppressions suppressions;

    private final MailProperties properties;

    EmailEventsController(final EmailSuppressions suppressions, final MailProperties properties) {
        this.suppressions = Objects.requireNonNull(suppressions, "suppressions must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
    }

    @Override
    public ResponseEntity<EmailEventReceived> receiveEmailEvent(final EmailProviderEvent emailProviderEvent,
            final @Nullable String xWebhookToken) {
        final String token = properties.webhookToken();
        if (token == null) {
            throw new EmailWebhookOffException();
        }
        if (xWebhookToken == null || !MessageDigest.isEqual(token.getBytes(StandardCharsets.UTF_8),
                xWebhookToken.getBytes(StandardCharsets.UTF_8))) {
            throw new EmailWebhookTokenException();
        }
        final Optional<String> reason = suppressions.record(emailProviderEvent.email(), emailProviderEvent.event());
        reason.ifPresent(value -> LOG.info("Suppressed an address after a {} event from the email provider", value));
        return ResponseEntity.ok(new EmailEventReceived(true));
    }
}
