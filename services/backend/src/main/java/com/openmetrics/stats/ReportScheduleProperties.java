package com.openmetrics.stats;

import java.net.URI;
import java.time.Duration;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings of scheduled email reports (feature A18), bound from {@code openmetrics.reports}.
 *
 * @param appUrl the web app's address, for the links in the emails: the report, confirming and unsubscribing
 * @param confirmationValidity how long the link of a confirmation email works
 */
@ConfigurationProperties("openmetrics.reports")
public record ReportScheduleProperties(
        @DefaultValue("http://localhost:3000") URI appUrl,
        @DefaultValue("14d") Duration confirmationValidity) {

    /**
     * Creates the settings.
     *
     * @param appUrl an absolute HTTP or HTTPS address
     * @param confirmationValidity positive
     */
    public ReportScheduleProperties {
        Objects.requireNonNull(appUrl, "appUrl must not be null");
        Objects.requireNonNull(confirmationValidity, "confirmationValidity must not be null");
        final String scheme = appUrl.getScheme();
        if (!("https".equals(scheme) || "http".equals(scheme)) || appUrl.getHost() == null) {
            throw new IllegalArgumentException("openmetrics.reports.app-url must be an absolute HTTP(S) address");
        }
        if (confirmationValidity.isNegative() || confirmationValidity.isZero()) {
            throw new IllegalArgumentException("openmetrics.reports.confirmation-validity must be positive");
        }
        final String text = appUrl.toString();
        appUrl = URI.create(text.endsWith("/") ? text.substring(0, text.length() - 1) : text);
    }

    /**
     * Returns an address of the web app.
     *
     * @param pathAndQuery the path, starting with {@code /}, and any query
     * @return the absolute address
     */
    public String link(final String pathAndQuery) {
        Objects.requireNonNull(pathAndQuery, "pathAndQuery must not be null");
        return appUrl + pathAndQuery;
    }
}
