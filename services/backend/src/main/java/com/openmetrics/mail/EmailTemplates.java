package com.openmetrics.mail;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Fills the templates of {@link EmailTemplate}: every {@code {{name}}} is replaced by its variable, HTML-escaped in the
 * HTML body. A message that may be unwanted (a scheduled report) carries an unsubscribe link in both bodies.
 */
final class EmailTemplates {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{([a-z][a-z0-9_]*)}}");

    private static final Map<Language, String> LAYOUTS = Map.of(Language.EN, read("layout.html"),
            Language.DE, read("de/layout.html"));

    private EmailTemplates() {
    }

    /**
     * A filled template.
     *
     * @param subject the subject line
     * @param text the plain-text body
     * @param html the HTML body
     */
    record Rendered(String subject, String text, String html) {
    }

    /**
     * Fills a template in English.
     *
     * @param template the template
     * @param variables a value for each of the template's variables, and no others
     * @param unsubscribeUrl the link that stops such emails, or {@code null} for an email the recipient asked for
     * @return the subject and both bodies
     * @throws IllegalArgumentException if a variable is missing or unknown
     */
    static Rendered render(final EmailTemplate template, final Map<String, String> variables,
            final @Nullable String unsubscribeUrl) {
        return render(template, Language.EN, variables, unsubscribeUrl);
    }

    /**
     * Fills a template in a language.
     *
     * @param template the template
     * @param language the language of the subject, the bodies and the unsubscribe note
     * @param variables a value for each of the template's variables, and no others
     * @param unsubscribeUrl the link that stops such emails, or {@code null} for an email the recipient asked for
     * @return the subject and both bodies
     * @throws IllegalArgumentException if a variable is missing or unknown
     */
    static Rendered render(final EmailTemplate template, final Language language, final Map<String, String> variables,
            final @Nullable String unsubscribeUrl) {
        Objects.requireNonNull(template, "template must not be null");
        Objects.requireNonNull(language, "language must not be null");
        Objects.requireNonNull(variables, "variables must not be null");
        if (!variables.keySet().equals(template.variables())) {
            final Set<String> missing = new HashSet<>(template.variables());
            missing.removeAll(variables.keySet());
            final Set<String> unknown = new HashSet<>(variables.keySet());
            unknown.removeAll(template.variables());
            throw new IllegalArgumentException("The " + template.fileName() + " email needs the variables "
                    + template.variables() + "; missing " + missing + ", unknown " + unknown);
        }
        final String subject = fill(template.subject(language), variables, false);
        final String folder = language == Language.EN ? "" : language.tag() + "/";
        String text = fill(read(folder + template.fileName() + ".txt"), variables, false);
        String footer = "";
        if (unsubscribeUrl != null) {
            text = text.stripTrailing() + "\n\n--\n" + language.text("To stop these emails: ",
                    "Um diese E-Mails abzubestellen: ") + unsubscribeUrl + "\n";
            footer = "<p style=\"color:#6b7280;font-size:12px\">" + language.text("To stop these emails, ",
                    "Um diese E-Mails nicht mehr zu erhalten, ") + "<a href=\"" + escape(unsubscribeUrl) + "\">"
                    + language.text("unsubscribe", "bestellen Sie sie ab") + "</a>.</p>";
        }
        final String body = fill(read(folder + template.fileName() + ".html"), variables, true);
        final String html = LAYOUTS.get(language).replace("{{subject}}", escape(subject)).replace("{{body}}", body)
                .replace("{{footer}}", footer);
        return new Rendered(subject, text, html);
    }

    private static String fill(final String source, final Map<String, String> variables, final boolean html) {
        final Matcher matcher = PLACEHOLDER.matcher(source);
        final StringBuilder result = new StringBuilder();
        while (matcher.find()) {
            final @Nullable String value = variables.get(matcher.group(1));
            if (value == null) {
                throw new IllegalStateException("Template placeholder without a variable: " + matcher.group(1));
            }
            matcher.appendReplacement(result, Matcher.quoteReplacement(html ? escape(value) : value));
        }
        matcher.appendTail(result);
        return result.toString();
    }

    /** Escapes text for HTML element content and attribute values. */
    static String escape(final String text) {
        final StringBuilder escaped = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            final char c = text.charAt(i);
            switch (c) {
                case '&' -> escaped.append("&amp;");
                case '<' -> escaped.append("&lt;");
                case '>' -> escaped.append("&gt;");
                case '"' -> escaped.append("&quot;");
                case '\'' -> escaped.append("&#39;");
                default -> escaped.append(c);
            }
        }
        return escaped.toString();
    }

    private static String read(final String name) {
        try (InputStream in = EmailTemplates.class.getResourceAsStream("/mail/" + name)) {
            if (in == null) {
                throw new IllegalStateException("Missing email template: mail/" + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }
}
