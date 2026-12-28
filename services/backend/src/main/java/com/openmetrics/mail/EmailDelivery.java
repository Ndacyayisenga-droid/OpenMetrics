package com.openmetrics.mail;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.jobs.Job;
import com.openmetrics.jobs.JobHandler;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * Delivers the {@code email} jobs that {@link Mailer} enqueues: renders the template and sends it over SMTP as
 * {@code multipart/alternative} with a plain-text and an HTML part. A failed attempt (the server is unreachable or
 * refuses the message) is retried by the job runner; the last failure fails the job and is reported as an error.
 * Logs name the template and the job only. A message to an address the email provider reported as bouncing, invalid,
 * blocked or complaining ({@link EmailSuppressions}) is dropped: the job succeeds without sending.
 *
 * <p>Only a worker with an SMTP server ({@code spring.mail.host}) has this handler; a worker without one leaves the
 * email jobs to one that has it.
 */
@Component
@OnlyInRoles(Role.WORKER)
@ConditionalOnExpression("!'${spring.mail.host:}'.isBlank()")
class EmailDelivery implements JobHandler {

    private static final Logger LOG = LoggerFactory.getLogger(EmailDelivery.class);

    private final JavaMailSender mail;

    private final MailProperties properties;

    private final EmailSuppressions suppressions;

    EmailDelivery(final JavaMailSender mail, final MailProperties properties, final EmailSuppressions suppressions) {
        this.mail = Objects.requireNonNull(mail, "mail must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.suppressions = Objects.requireNonNull(suppressions, "suppressions must not be null");
    }

    @Override
    public String type() {
        return Mailer.JOB_TYPE;
    }

    @Override
    public void handle(final Job job) throws MessagingException {
        final JsonNode payload = job.payload();
        final EmailTemplate template = EmailTemplate.fromFileName(payload.get("template").asString());
        final String to = payload.get("to").asString();
        if (suppressions.isSuppressed(to)) {
            LOG.info("Dropped the {} email of job {}: the email provider reported the address as undeliverable",
                    template.fileName(), job.id());
            return;
        }
        final Map<String, String> variables = new HashMap<>();
        payload.get("variables").properties().forEach(entry -> variables.put(entry.getKey(), entry.getValue().asString()));
        final JsonNode unsubscribe = payload.get("unsubscribe_url");
        final @Nullable String unsubscribeUrl = unsubscribe == null || unsubscribe.isNull() ? null : unsubscribe.asString();
        // Jobs queued before emails had a language have none: English.
        final JsonNode language = payload.get("language");
        final EmailTemplates.Rendered rendered = EmailTemplates.render(template,
                Language.of(language == null || language.isNull() ? null : language.asString()), variables,
                unsubscribeUrl);

        final MimeMessage message = mail.createMimeMessage();
        final MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
        helper.setFrom(properties.from());
        if (properties.replyTo() != null) {
            helper.setReplyTo(properties.replyTo());
        }
        helper.setTo(to);
        helper.setSubject(rendered.subject());
        helper.setText(rendered.text(), rendered.html());
        // RFC 3834: no auto-replies to a message a machine sent.
        message.setHeader("Auto-Submitted", "auto-generated");
        if (unsubscribeUrl != null) {
            // RFC 8058 one-click unsubscribe, which large mailbox providers require of bulk senders.
            message.setHeader("List-Unsubscribe", "<" + unsubscribeUrl + ">");
            message.setHeader("List-Unsubscribe-Post", "List-Unsubscribe=One-Click");
        }
        mail.send(message);
        LOG.info("Sent the {} email of job {} (attempt {})", template.fileName(), job.id(), job.attempt());
    }
}
