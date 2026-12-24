package com.openmetrics.stats;

import java.net.URI;
import java.time.Duration;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Where the job {@link FxRates} loads the euro reference rates from.
 *
 * @param url the folder of the European Central Bank's files {@value FxRates#RECENT} and {@value FxRates#HISTORY},
 *     ending with {@code /}
 * @param timeout how long one download may take
 */
@ConfigurationProperties("openmetrics.stats.fx-rates")
public record FxRatesProperties(
        @DefaultValue("https://www.ecb.europa.eu/stats/eurofxref/") URI url,
        @DefaultValue("60s") Duration timeout) {

    /**
     * Creates the settings.
     *
     * @param url an absolute {@code http} or {@code https} URL ending with {@code /}
     * @param timeout positive
     */
    public FxRatesProperties {
        Objects.requireNonNull(url, "url must not be null");
        Objects.requireNonNull(timeout, "timeout must not be null");
        if (!("https".equals(url.getScheme()) || "http".equals(url.getScheme())) || !url.getPath().endsWith("/")) {
            throw new IllegalArgumentException("url must be an http(s) URL ending with /");
        }
        if (timeout.isNegative() || timeout.isZero()) {
            throw new IllegalArgumentException("timeout must be positive");
        }
    }
}
