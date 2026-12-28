package com.openmetrics.notifications;

import java.net.URI;
import java.time.Duration;
import java.util.Locale;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings of notifications, bound from {@code openmetrics.notifications} ({@code OPENMETRICS_NOTIFICATIONS_...}).
 *
 * @param appUrl the web app's address, for the links in emails
 * @param retention how long a notification is kept
 * @param cleanupInterval how often older notifications are deleted
 */
@ConfigurationProperties("openmetrics.notifications")
record NotificationProperties(
        @DefaultValue("http://localhost:3000") URI appUrl,
        @DefaultValue("90d") Duration retention,
        @DefaultValue("6h") Duration cleanupInterval) {

    NotificationProperties {
        Objects.requireNonNull(appUrl, "appUrl must not be null");
        Objects.requireNonNull(retention, "retention must not be null");
        Objects.requireNonNull(cleanupInterval, "cleanupInterval must not be null");
        final String scheme = appUrl.getScheme() == null ? "" : appUrl.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https") || appUrl.getHost() == null) {
            throw new IllegalArgumentException(
                    "openmetrics.notifications.app-url must be an absolute HTTP or HTTPS address");
        }
        if (retention.isNegative() || retention.isZero()) {
            throw new IllegalArgumentException("openmetrics.notifications.retention must be positive");
        }
    }

    /** The web app's address for a path, such as {@code /billing}. */
    String link(final String path) {
        final String base = appUrl.toString();
        return (base.endsWith("/") ? base.substring(0, base.length() - 1) : base) + path;
    }
}
