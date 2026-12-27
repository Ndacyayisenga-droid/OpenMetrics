package com.openmetrics.mail;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import java.util.Map;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Sends the test email at startup when {@code openmetrics.mail.test-to} is set, so an operator can check the SMTP
 * settings and the sender domain's records (docs/production.md, "Email"); remove the setting afterwards.
 */
@Component
@OnlyInRoles(Role.APP)
class MailTest implements ApplicationRunner {

    private static final Logger LOG = LoggerFactory.getLogger(MailTest.class);

    private final Mailer mailer;

    private final MailProperties properties;

    MailTest(final Mailer mailer, final MailProperties properties) {
        this.mailer = Objects.requireNonNull(mailer, "mailer must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
    }

    @Override
    public void run(final ApplicationArguments arguments) {
        final String to = properties.testTo();
        if (to == null) {
            return;
        }
        try {
            mailer.send(to, EmailTemplate.TEST, Map.of());
        } catch (final IllegalArgumentException exception) {
            LOG.warn("openmetrics.mail.test-to is not a valid email address: no test email is sent");
        }
    }
}
