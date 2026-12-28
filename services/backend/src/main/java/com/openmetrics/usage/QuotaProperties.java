package com.openmetrics.usage;

import java.net.URI;
import java.time.Duration;
import java.util.Locale;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The limit policy of quotas (docs/ARCHITECTURE.md section 11.3), bound from {@code openmetrics.usage.quota}
 * ({@code OPENMETRICS_USAGE_QUOTA_APP_URL}, ...). The numbers are placeholders until the owner decides the limit policy
 * (#382).
 *
 * @param appUrl the web app's address, for the link in the quota emails
 * @param softShare the share of the allowance at which the owners are warned, more than 0 and less than 1
 * @param gracePeriod how long events are still accepted after the allowance is reached
 */
@ConfigurationProperties("openmetrics.usage.quota")
record QuotaProperties(
        @DefaultValue("http://localhost:3000") URI appUrl,
        @DefaultValue("0.8") double softShare,
        @DefaultValue("7d") Duration gracePeriod) {

    QuotaProperties {
        Objects.requireNonNull(appUrl, "appUrl must not be null");
        Objects.requireNonNull(gracePeriod, "gracePeriod must not be null");
        final String scheme = appUrl.getScheme() == null ? "" : appUrl.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https") || appUrl.getHost() == null) {
            throw new IllegalArgumentException("openmetrics.usage.quota.app-url must be an absolute HTTP or HTTPS address");
        }
        if (!(softShare > 0 && softShare < 1)) {
            throw new IllegalArgumentException("openmetrics.usage.quota.soft-share must be more than 0 and less than 1");
        }
        if (gracePeriod.isNegative()) {
            throw new IllegalArgumentException("openmetrics.usage.quota.grace-period must not be negative");
        }
    }

    /** The web app's address for a path, such as {@code /billing}. */
    String link(final String path) {
        final String base = appUrl.toString();
        return (base.endsWith("/") ? base.substring(0, base.length() - 1) : base) + path;
    }
}
