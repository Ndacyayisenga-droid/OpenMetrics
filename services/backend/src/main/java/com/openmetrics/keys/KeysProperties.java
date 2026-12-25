package com.openmetrics.keys;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings of the secret API keys, bound from {@code openmetrics.keys} (environment variables
 * {@code OPENMETRICS_KEYS_...}).
 *
 * @param rateLimitWindow the length of a rate-limit window; counts start again when it ends
 * @param rateLimitPerKey requests one API key may make per window, from all clients together
 * @param rateLimitMaxEntries how many keys the rate limiter tracks at most; the least used are dropped first
 * @param statsQueriesPerKey how many Stats API requests one API key may have running at the same time, in this
 *     process; more at once are refused with {@code 429}, so one key cannot occupy the query capacity of all
 */
@ConfigurationProperties("openmetrics.keys")
public record KeysProperties(
        @DefaultValue("1m") Duration rateLimitWindow,
        @DefaultValue("600") int rateLimitPerKey,
        @DefaultValue("10000") int rateLimitMaxEntries,
        @DefaultValue("4") int statsQueriesPerKey) {

    /**
     * Creates the settings.
     *
     * @param rateLimitWindow the length of a rate-limit window; at least one second
     * @param rateLimitPerKey requests per key and window; positive
     * @param rateLimitMaxEntries keys tracked at most; positive
     * @param statsQueriesPerKey Stats API requests per key at the same time; positive
     */
    public KeysProperties {
        if (rateLimitWindow == null || rateLimitWindow.compareTo(Duration.ofSeconds(1)) < 0) {
            throw new IllegalArgumentException("openmetrics.keys.rate-limit-window must be at least 1s");
        }
        if (rateLimitPerKey < 1) {
            throw new IllegalArgumentException("openmetrics.keys.rate-limit-per-key must be positive");
        }
        if (rateLimitMaxEntries < 1) {
            throw new IllegalArgumentException("openmetrics.keys.rate-limit-max-entries must be positive");
        }
        if (statsQueriesPerKey < 1) {
            throw new IllegalArgumentException("openmetrics.keys.stats-queries-per-key must be positive");
        }
    }
}
