package com.openmetrics.mail;

import com.openmetrics.jobs.JobQueue;
import com.openmetrics.jobs.JobRequest;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

/**
 * Sends transactional email: checks the message, then enqueues an {@code email} job, which a worker delivers over SMTP
 * with retries ({@link EmailDelivery}). Sending is asynchronous, so a slow or unreachable mail server never holds up a
 * request. Without {@code spring.mail.host} nothing is sent, and a warning names the template.
 */
@Service
public class Mailer {

    /** The type of the jobs that deliver email. */
    public static final String JOB_TYPE = "email";

    private static final Logger LOG = LoggerFactory.getLogger(Mailer.class);

    private final JobQueue jobs;

    private final MailProperties properties;

    private final boolean enabled;

    /** A blank {@code spring.mail.host}, as a Compose file sets for an unset variable, means no server too. */
    Mailer(final JobQueue jobs, final MailProperties properties, final ObjectProvider<JavaMailSender> sender,
            @Value("${spring.mail.host:}") final String host) {
        this.jobs = Objects.requireNonNull(jobs, "jobs must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        Objects.requireNonNull(sender, "sender must not be null");
        this.enabled = !host.isBlank() && sender.getIfAvailable() != null;
    }

    /**
     * Returns whether email is configured.
     *
     * @return {@code true} if an SMTP server is set ({@code spring.mail.host})
     */
    public boolean enabled() {
        return enabled;
    }

    /**
     * Sends an email the recipient asked for, such as a finished export.
     *
     * @param to the recipient's address
     * @param template the email
     * @param variables a value for each of the template's variables
     * @return the delivery job, or empty if email is not configured
     * @throws IllegalArgumentException if the address is not valid or a variable is missing or unknown
     */
    public Optional<UUID> send(final String to, final EmailTemplate template, final Map<String, String> variables) {
        return send(to, template, variables, null);
    }

    /**
     * Sends an email, with an unsubscribe link for one the recipient may not want every time, such as a scheduled
     * report. The link goes into both bodies and the {@code List-Unsubscribe} header.
     *
     * @param to the recipient's address
     * @param template the email
     * @param variables a value for each of the template's variables
     * @param unsubscribeUrl the HTTPS link that stops these emails, or {@code null} for none
     * @return the delivery job, or empty if email is not configured
     * @throws IllegalArgumentException if the address is not valid or a variable is missing or unknown
     */
    public Optional<UUID> send(final String to, final EmailTemplate template, final Map<String, String> variables,
            final @Nullable String unsubscribeUrl) {
        return send(to, template, Language.EN, variables, unsubscribeUrl);
    }

    /**
     * Sends an email the recipient asked for in their language.
     *
     * @param to the recipient's address
     * @param template the email
     * @param language the recipient's language
     * @param variables a value for each of the template's variables, written in that language
     * @return the delivery job, or empty if email is not configured
     * @throws IllegalArgumentException if the address is not valid or a variable is missing or unknown
     */
    public Optional<UUID> send(final String to, final EmailTemplate template, final Language language,
            final Map<String, String> variables) {
        return send(to, template, language, variables, null);
    }

    /**
     * Sends an email in the recipient's language, with an unsubscribe link for one they may not want every time.
     *
     * @param to the recipient's address
     * @param template the email
     * @param language the recipient's language
     * @param variables a value for each of the template's variables, written in that language
     * @param unsubscribeUrl the HTTPS link that stops these emails, or {@code null} for none
     * @return the delivery job, or empty if email is not configured
     * @throws IllegalArgumentException if the address is not valid or a variable is missing or unknown
     */
    public Optional<UUID> send(final String to, final EmailTemplate template, final Language language,
            final Map<String, String> variables, final @Nullable String unsubscribeUrl) {
        Objects.requireNonNull(to, "to must not be null");
        Objects.requireNonNull(template, "template must not be null");
        Objects.requireNonNull(language, "language must not be null");
        Objects.requireNonNull(variables, "variables must not be null");
        final String address = address(to);
        // Rendered once here, so a mistake fails the caller instead of every delivery attempt.
        EmailTemplates.render(template, language, variables, unsubscribeUrl);
        if (!enabled()) {
            LOG.warn("Email is not configured (spring.mail.host): the {} email is not sent", template.fileName());
            return Optional.empty();
        }
        final Map<String, Object> payload = new HashMap<>();
        payload.put("to", address);
        payload.put("template", template.fileName());
        payload.put("language", language.tag());
        payload.put("variables", Map.copyOf(variables));
        payload.put("unsubscribe_url", unsubscribeUrl);
        final UUID id = jobs.enqueue(JobRequest.of(JOB_TYPE, payload).withMaxAttempts(properties.maxAttempts()));
        LOG.info("Queued the {} email as job {}", template.fileName(), id);
        return Optional.of(id);
    }

    /** The address alone, checked: one mailbox without a display name, so a sender cannot smuggle in more. */
    static String address(final String to) {
        try {
            final InternetAddress parsed = new InternetAddress(to.strip(), true);
            parsed.validate();
            if (parsed.getPersonal() != null || parsed.isGroup()) {
                throw new IllegalArgumentException("Not a single email address");
            }
            return parsed.getAddress();
        } catch (final AddressException exception) {
            throw new IllegalArgumentException("Not a valid email address", exception);
        }
    }
}
