package com.openmetrics.mail;

import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * An email the backend sends. Each has a plain-text and an HTML body in {@code src/main/resources/mail}
 * ({@code <name>.txt} and {@code <name>.html}), in English, with {@code {{variable}}} placeholders that the sender
 * fills; the HTML body goes into {@code layout.html}.
 */
public enum EmailTemplate {

    /** Checks the SMTP settings ({@code openmetrics.mail.test-to}). */
    TEST("Open Metrics can send email", Set.of()),

    /** An export the recipient asked for is ready (Exports module). */
    EXPORT_READY("Your export of {{site_name}} is ready", Set.of("site_name", "dataset", "format", "period", "rows",
            "download_url", "link_expires", "file_expires"));

    private final String subject;

    private final Set<String> variables;

    EmailTemplate(final String subject, final Set<String> variables) {
        this.subject = subject;
        this.variables = Set.copyOf(variables);
    }

    /**
     * Returns the subject line, which may hold placeholders too.
     *
     * @return the subject
     */
    public String subject() {
        return subject;
    }

    /**
     * Returns the variables a sender must give.
     *
     * @return the names of the placeholders
     */
    public Set<String> variables() {
        return variables;
    }

    /**
     * Returns the template's name: its file names and its name in the job payload.
     *
     * @return the lowercase name, for example {@code test}
     */
    public String fileName() {
        return name().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    /**
     * Returns the template with a name.
     *
     * @param name the name, for example {@code test}
     * @return the template
     * @throws IllegalArgumentException if no template has this name
     */
    public static EmailTemplate fromFileName(final String name) {
        Objects.requireNonNull(name, "name must not be null");
        for (final EmailTemplate template : values()) {
            if (template.fileName().equals(name)) {
                return template;
            }
        }
        throw new IllegalArgumentException("Unknown email template: " + name);
    }
}
