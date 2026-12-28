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
            "download_url", "link_expires", "file_expires")),

    /** A scheduled report's numbers for its last period (Stats module, feature A18); sent with an unsubscribe link. */
    SCHEDULED_REPORT("{{report_name}} of {{site_name}}: {{period}}", Set.of("site_name", "report_name", "period",
            "summary", "report_url", "frequency")),

    /** Asks an address that is not a member's to confirm before it gets a scheduled report (feature A18). */
    REPORT_CONFIRMATION("Confirm the {{report_name}} report of {{site_name}}", Set.of("site_name", "report_name",
            "frequency", "confirm_url", "link_expires")),

    /** Invites someone to an organization with a role (Teams module, feature C4). */
    INVITATION("{{inviter}} invited you to {{organization_name}} on Open Metrics", Set.of("inviter",
            "organization_name", "role", "email", "accept_url", "link_expires", "account_note")),

    /** An organization used most of an allowance of its plan (Usage module, feature C7). */
    QUOTA_SOFT("{{organization_name}} used {{percent}}% of its {{scope}} this month", Set.of("organization_name",
            "scope", "events", "allowance", "percent", "period_ends", "usage_url")),

    /** An organization reached an allowance: the grace period starts (Usage module, feature C7). */
    QUOTA_GRACE("{{organization_name}} reached its {{scope}}: events are accepted until {{grace_ends}}",
            Set.of("organization_name", "scope", "events", "allowance", "grace_ends", "period_ends", "usage_url")),

    /** The grace period ended above the allowance: events are refused (Usage module, feature C7). */
    QUOTA_HARD("{{organization_name}}: new events are refused until {{resumes}}", Set.of("organization_name",
            "scope", "events", "allowance", "resumes", "usage_url")),

    /** Stripe could not collect a payment of the subscription; it retries (Billing module, feature C6). */
    BILLING_PAYMENT_FAILED("{{organization_name}}: a payment failed", Set.of("organization_name", "billing_url")),

    /** The subscription ended, and the organization is on the default plan again (Billing module, feature C6). */
    BILLING_ENDED("{{organization_name}}: your subscription has ended", Set.of("organization_name", "plan_name",
            "billing_url")),

    /** A trial ends in a few days (Billing module, feature C6). */
    BILLING_TRIAL_ENDING("{{organization_name}}: your trial ends on {{trial_ends}}", Set.of("organization_name",
            "trial_ends", "billing_url")),

    /**
     * A notification without an email of its own, such as an alert or a role change (Notifications module, feature
     * C8): its title, text and a link to its cause.
     */
    NOTIFICATION("{{title}}", Set.of("title", "body", "link_url", "settings_url"));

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
