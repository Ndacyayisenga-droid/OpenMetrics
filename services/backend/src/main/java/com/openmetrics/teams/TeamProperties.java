package com.openmetrics.teams;

import java.net.URI;
import java.time.Duration;
import java.util.Locale;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings of team invitations, bound from {@code openmetrics.teams} ({@code OPENMETRICS_TEAMS_APP_URL}, ...).
 *
 * @param appUrl the web app's address, for the link in the invitation email
 * @param invitationValidity how long an invitation link works
 * @param maxOpenInvitations how many open invitations an organization may have
 * @param endedRetention how long an ended (accepted, revoked or expired) invitation is kept before it is deleted
 * @param cleanupInterval how often ended invitations are deleted
 */
@ConfigurationProperties("openmetrics.teams")
record TeamProperties(
        @DefaultValue("http://localhost:3000") URI appUrl,
        @DefaultValue("7d") Duration invitationValidity,
        @DefaultValue("50") int maxOpenInvitations,
        @DefaultValue("30d") Duration endedRetention,
        @DefaultValue("1h") Duration cleanupInterval) {

    TeamProperties {
        Objects.requireNonNull(appUrl, "appUrl must not be null");
        Objects.requireNonNull(invitationValidity, "invitationValidity must not be null");
        Objects.requireNonNull(endedRetention, "endedRetention must not be null");
        Objects.requireNonNull(cleanupInterval, "cleanupInterval must not be null");
        final String scheme = appUrl.getScheme() == null ? "" : appUrl.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https") || appUrl.getHost() == null) {
            throw new IllegalArgumentException("openmetrics.teams.app-url must be an absolute HTTP or HTTPS address");
        }
        if (invitationValidity.isNegative() || invitationValidity.isZero()) {
            throw new IllegalArgumentException("openmetrics.teams.invitation-validity must be positive");
        }
        if (maxOpenInvitations < 1) {
            throw new IllegalArgumentException("openmetrics.teams.max-open-invitations must be at least 1");
        }
        if (endedRetention.isNegative()) {
            throw new IllegalArgumentException("openmetrics.teams.ended-retention must not be negative");
        }
    }

    /** The web app's address for a path, such as {@code /invitations/accept#token=...}. */
    String link(final String pathAndFragment) {
        final String base = appUrl.toString();
        return (base.endsWith("/") ? base.substring(0, base.length() - 1) : base) + pathAndFragment;
    }
}
