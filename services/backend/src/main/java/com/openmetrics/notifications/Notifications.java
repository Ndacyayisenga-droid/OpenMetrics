package com.openmetrics.notifications;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.mail.EmailTemplate;
import com.openmetrics.mail.Language;
import com.openmetrics.mail.Mailer;
import com.openmetrics.notifications.NotificationRepository.Channels;
import com.openmetrics.notifications.NotificationRepository.Recipient;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Sends notifications (feature C8): to each recipient once per cause ({@link Notice#dedupeKey()}), in the
 * notification centre and by email as the recipient chose for the kind. A required kind goes by every channel it has,
 * whatever the recipient chose. The notification is stored also when the recipient gets it by email only, so a cause
 * that repeats is not emailed again. Emails are queued (mail module), so sending never waits for the mail server.
 */
@Service
@OnlyInRoles({Role.APP, Role.WORKER})
public class Notifications {

    /** The organization roles of the people billing and usage limits concern. */
    private static final List<String> OWNERS = List.of("owner");

    /** The settings page, for the link at the end of a generic email. */
    static final String SETTINGS_PATH = "/settings?tab=notifications";

    private static final Logger LOG = LoggerFactory.getLogger(Notifications.class);

    private final NotificationRepository repository;

    private final Mailer mailer;

    private final NotificationProperties properties;

    Notifications(final NotificationRepository repository, final Mailer mailer,
            final NotificationProperties properties) {
        this.repository = Objects.requireNonNull(repository, "repository must not be null");
        this.mailer = Objects.requireNonNull(mailer, "mailer must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
    }

    /**
     * Sends a notification to the owners of its organization.
     *
     * @param notice the notification, with an organization
     * @return how many recipients got it for the first time
     * @throws IllegalArgumentException if the notice has no organization
     */
    public int sendToOwners(final Notice notice) {
        return send(notice, repository.members(organization(notice), OWNERS));
    }

    /**
     * Sends a notification to every member of its organization.
     *
     * @param notice the notification, with an organization
     * @return how many recipients got it for the first time
     * @throws IllegalArgumentException if the notice has no organization
     */
    public int sendToMembers(final Notice notice) {
        return send(notice, repository.members(organization(notice), List.of()));
    }

    /**
     * Sends a notification to users.
     *
     * @param notice the notification
     * @param userIds the recipients; ones that do not exist are left out
     * @return how many recipients got it for the first time
     */
    public int send(final Notice notice, final Collection<UUID> userIds) {
        Objects.requireNonNull(notice, "notice must not be null");
        return send(notice, repository.users(List.copyOf(userIds)));
    }

    /**
     * Sends a notification to the user with an address, if there is one.
     *
     * @param notice the notification
     * @param email the address, compared without regard to case
     * @return 1 if the user got it for the first time, else 0
     */
    public int sendToAddress(final Notice notice, final String email) {
        Objects.requireNonNull(notice, "notice must not be null");
        Objects.requireNonNull(email, "email must not be null");
        return send(notice, repository.userWithEmail(email.strip()));
    }

    private int send(final Notice notice, final List<Recipient> recipients) {
        int sent = 0;
        for (final Recipient recipient : recipients) {
            final Channels channels = channels(notice.kind(), repository.settings(recipient.userId())
                    .getOrDefault(notice.kind().key(), Channels.DEFAULT));
            if (!channels.email() && !channels.inApp()) {
                continue;
            }
            final Notice.Content content = notice.content(recipient.language());
            if (!repository.insert(recipient.userId(), notice, content, channels.inApp())) {
                continue;
            }
            sent++;
            final @Nullable String address = recipient.email();
            if (channels.email() && address != null && !address.isBlank()) {
                email(address, notice, recipient.language(), content);
            }
        }
        return sent;
    }

    private void email(final String address, final Notice notice, final Language language,
            final Notice.Content content) {
        try {
            final EmailTemplate template = notice.email();
            if (template != null) {
                mailer.send(address, template, language, content.emailVariables());
            } else {
                mailer.send(address, EmailTemplate.NOTIFICATION, language, Map.of("title", content.title(), "body",
                        content.body(), "link_url", properties.link(notice.link() == null ? "/" : notice.link()),
                        "settings_url", properties.link(SETTINGS_PATH)));
            }
        } catch (final IllegalArgumentException exception) {
            LOG.warn("Could not email a {} notification: {}", notice.kind().key(), exception.getMessage());
        }
    }

    /** The channels a kind goes by for a user's setting. */
    static Channels channels(final NotificationKind kind, final Channels setting) {
        if (kind.required()) {
            return new Channels(kind.emailable(), true);
        }
        return new Channels(kind.emailable() && setting.email(), setting.inApp());
    }

    private static UUID organization(final Notice notice) {
        Objects.requireNonNull(notice, "notice must not be null");
        final @Nullable UUID organizationId = notice.organizationId();
        if (organizationId == null) {
            throw new IllegalArgumentException("The notice has no organization");
        }
        return organizationId;
    }
}
