package com.openmetrics.notifications;

import java.util.Arrays;
import java.util.Optional;

/** The kinds of notification (contracts/openapi.yaml, {@code NotificationKind}), each with its channels' rules. */
public enum NotificationKind {

    /** The soft limit of an event allowance (owners). */
    USAGE_SOFT("usage_soft", false, true),

    /** The grace period of an event allowance (owners). */
    USAGE_GRACE("usage_grace", false, true),

    /** Events are refused at the hard limit (owners); required. */
    USAGE_HARD("usage_hard", true, true),

    /** A trial ends in a few days (owners); required. */
    BILLING_TRIAL_ENDING("billing_trial_ending", true, true),

    /** Early access ends on an announced day (owners); required. */
    BILLING_EARLY_ACCESS_ENDING("billing_early_access_ending", true, true),

    /** A payment failed (owners); required. */
    BILLING_PAYMENT_FAILED("billing_payment_failed", true, true),

    /** The subscription ended (owners); required. */
    BILLING_ENDED("billing_ended", true, true),

    /** An invitation to the user's address; in the app only, since the invitation email is always sent. */
    TEAM_INVITED("team_invited", false, false),

    /** The user's role in an organization changed. */
    TEAM_ROLE_CHANGED("team_role_changed", false, true),

    /** A traffic alert of a site (every member). */
    ALERT_TRAFFIC("alert_traffic", false, true),

    /** A goal alert of a site (every member). */
    ALERT_GOAL("alert_goal", false, true),

    /** Staff suspended or resumed event collection for abuse (owners); required. */
    SUSPENSION("suspension", true, true);

    private final String key;

    private final boolean required;

    private final boolean emailable;

    NotificationKind(final String key, final boolean required, final boolean emailable) {
        this.key = key;
        this.required = required;
        this.emailable = emailable;
    }

    /**
     * Returns the kind's name in the API and the database.
     *
     * @return for example {@code usage_soft}
     */
    public String key() {
        return key;
    }

    /**
     * Returns whether the kind is always sent by every channel it has.
     *
     * @return true for billing and the hard limit
     */
    public boolean required() {
        return required;
    }

    /**
     * Returns whether the kind can be sent by email.
     *
     * @return false for kinds whose email another module sends
     */
    public boolean emailable() {
        return emailable;
    }

    /**
     * The kind with a name.
     *
     * @param key the name
     * @return the kind, or empty if there is none
     */
    public static Optional<NotificationKind> of(final String key) {
        return Arrays.stream(values()).filter(kind -> kind.key.equals(key)).findFirst();
    }
}
