package com.openmetrics.notifications;

import com.openmetrics.mail.EmailTemplate;
import com.openmetrics.mail.Language;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;

/**
 * A notification to send: what the notification centre shows, and the email, written in every {@link Language} so
 * that each recipient gets theirs.
 *
 * @param kind the kind, which decides the channels
 * @param organizationId the organization it is about, or null
 * @param contents the title, text and email variables in each language
 * @param link a path in the web app to the cause, starting with {@code /}, or null
 * @param dedupeKey identifies the cause: a recipient gets one notification per key
 * @param email the email template, or null for the generic one ({@code notification}: title, body and link)
 */
public record Notice(NotificationKind kind, @Nullable UUID organizationId, Map<Language, Content> contents,
        @Nullable String link, String dedupeKey, @Nullable EmailTemplate email) {

    /**
     * What a notification says in one language.
     *
     * @param title a short title, at most 200 characters (longer ones are cut)
     * @param body the text, at most 2000 characters (longer ones are cut)
     * @param emailVariables the email template's variables; ignored for the generic one
     */
    public record Content(String title, String body, Map<String, String> emailVariables) {

        /**
         * Checks the arguments.
         *
         * @throws NullPointerException if an argument is null
         */
        public Content {
            Objects.requireNonNull(title, "title must not be null");
            Objects.requireNonNull(body, "body must not be null");
            emailVariables = Map.copyOf(Objects.requireNonNull(emailVariables, "emailVariables must not be null"));
        }

        /**
         * A title and text for the generic email.
         *
         * @param title the title
         * @param body the text
         * @return the content
         */
        public static Content of(final String title, final String body) {
            return new Content(title, body, Map.of());
        }
    }

    /**
     * Checks the arguments.
     *
     * @throws NullPointerException if a required argument is null
     * @throws IllegalArgumentException if a language has no content, the link is not a path or the key is empty or
     *         longer than 300 characters
     */
    public Notice {
        Objects.requireNonNull(kind, "kind must not be null");
        Objects.requireNonNull(contents, "contents must not be null");
        Objects.requireNonNull(dedupeKey, "dedupeKey must not be null");
        for (final Language language : Language.values()) {
            if (!contents.containsKey(language)) {
                throw new IllegalArgumentException("No content in " + language.tag());
            }
        }
        contents = Map.copyOf(contents);
        if (link != null && (!link.startsWith("/") || link.length() > 500)) {
            throw new IllegalArgumentException("link must be a path of at most 500 characters");
        }
        if (dedupeKey.isEmpty() || dedupeKey.length() > 300) {
            throw new IllegalArgumentException("dedupeKey must have 1 to 300 characters");
        }
    }

    /**
     * A notification whose email is the generic one, with the same text in every language, such as one a staff
     * member wrote.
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
        return localized(kind, organizationId, link, dedupeKey, language -> Content.of(title, body));
    }

    /**
     * A notification written in each language, whose email is the generic one until {@link #withEmail} names
     * another.
     *
     * @param kind the kind
     * @param organizationId the organization, or null
     * @param link the path of the cause, or null
     * @param dedupeKey identifies the cause
     * @param content what it says in a language
     * @return the notice
     */
    public static Notice localized(final NotificationKind kind, final @Nullable UUID organizationId,
            final @Nullable String link, final String dedupeKey, final Function<Language, Content> content) {
        Objects.requireNonNull(content, "content must not be null");
        final Map<Language, Content> contents = new EnumMap<>(Language.class);
        for (final Language language : Language.values()) {
            contents.put(language, Objects.requireNonNull(content.apply(language), "content must not return null"));
        }
        return new Notice(kind, organizationId, contents, link, dedupeKey, null);
    }

    /**
     * The same notification with its own email template, whose variables each content holds.
     *
     * @param template the template
     * @return the notice
     */
    public Notice withEmail(final EmailTemplate template) {
        return new Notice(kind, organizationId, contents, link, dedupeKey,
                Objects.requireNonNull(template, "template must not be null"));
    }

    /**
     * The same notification with its own email template and the same variables in every language.
     *
     * @param template the template
     * @param variables its variables
     * @return the notice
     */
    public Notice withEmail(final EmailTemplate template, final Map<String, String> variables) {
        Objects.requireNonNull(variables, "variables must not be null");
        final Map<Language, Content> withVariables = new EnumMap<>(Language.class);
        contents.forEach((language, content) -> withVariables.put(language,
                new Content(content.title(), content.body(), variables)));
        return new Notice(kind, organizationId, withVariables, link, dedupeKey,
                Objects.requireNonNull(template, "template must not be null"));
    }

    /**
     * Returns what the notification says in a language.
     *
     * @param language the language
     * @return the content
     */
    public Content content(final Language language) {
        return contents.get(Objects.requireNonNull(language, "language must not be null"));
    }

    /**
     * Returns the English title, for logs and tests.
     *
     * @return the title
     */
    public String title() {
        return content(Language.EN).title();
    }
}
