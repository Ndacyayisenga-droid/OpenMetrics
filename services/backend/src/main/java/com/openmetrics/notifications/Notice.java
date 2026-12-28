package com.openmetrics.notifications;

import com.openmetrics.mail.EmailTemplate;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A notification to send: what the notification centre shows, and the email.
 *
 * @param kind the kind, which decides the channels
 * @param organizationId the organization it is about, or null
 * @param title a short title, at most 200 characters (longer ones are cut)
 * @param body the text, at most 2000 characters (longer ones are cut)
 * @param link a path in the web app to the cause, starting with {@code /}, or null
 * @param dedupeKey identifies the cause: a recipient gets one notification per key
 * @param email the email template, or null for the generic one ({@code notification}: title, body and link)
 * @param emailVariables the template's variables; ignored for the generic one
 */
public record Notice(NotificationKind kind, @Nullable UUID organizationId, String title, String body,
        @Nullable String link, String dedupeKey, @Nullable EmailTemplate email, Map<String, String> emailVariables) {

    /**
     * Checks the arguments.
     *
     * @throws NullPointerException if a required argument is null
     * @throws IllegalArgumentException if the link is not a path or the key is empty or longer than 300 characters
     */
    public Notice {
        Objects.requireNonNull(kind, "kind must not be null");
        Objects.requireNonNull(title, "title must not be null");
        Objects.requireNonNull(body, "body must not be null");
        Objects.requireNonNull(dedupeKey, "dedupeKey must not be null");
        emailVariables = Map.copyOf(Objects.requireNonNull(emailVariables, "emailVariables must not be null"));
        if (link != null && (!link.startsWith("/") || link.length() > 500)) {
            throw new IllegalArgumentException("link must be a path of at most 500 characters");
        }
        if (dedupeKey.isEmpty() || dedupeKey.length() > 300) {
            throw new IllegalArgumentException("dedupeKey must have 1 to 300 characters");
        }
    }

    /**
     * A notification whose email is the generic one.
     *
     * @param kind the kind
     * @param organizationId the organization, or null
     * @param title the title
     * @param body the text
     * @param link the path of the cause, or null
     * @param dedupeKey identifies the cause
     * @return the notice
     */
    public static Notice of(final NotificationKind kind, final @Nullable UUID organizationId, final String title,
            final String body, final @Nullable String link, final String dedupeKey) {
        return new Notice(kind, organizationId, title, body, link, dedupeKey, null, Map.of());
    }

    /**
     * The same notification with its own email template.
     *
     * @param template the template
     * @param variables its variables
     * @return the notice
     */
    public Notice withEmail(final EmailTemplate template, final Map<String, String> variables) {
        return new Notice(kind, organizationId, title, body, link, dedupeKey, template, variables);
    }
}
