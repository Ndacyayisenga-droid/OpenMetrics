package com.openmetrics.explorer;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings of the Event Explorer feed, bound from {@code openmetrics.explorer} (environment variables
 * {@code OPENMETRICS_EXPLORER_...}).
 *
 * @param pollInterval how often each watched site and environment is asked for new events
 * @param overlap how far back each poll looks again, so that events stored late (a request that took longer than a
 *     later one) are still sent; events already sent are recognized by their ID
 * @param heartbeatInterval how often an idle stream gets a comment line, so proxies keep it open
 * @param streamTimeout how long a stream stays open before the server ends it and the client reconnects
 * @param streamsPerUser streams one user may have open at a time, in this process
 * @param maxStreams streams this process keeps open at a time
 */
@ConfigurationProperties("openmetrics.explorer")
public record ExplorerProperties(
        @DefaultValue("1s") Duration pollInterval,
        @DefaultValue("5s") Duration overlap,
        @DefaultValue("15s") Duration heartbeatInterval,
        @DefaultValue("10m") Duration streamTimeout,
        @DefaultValue("5") int streamsPerUser,
        @DefaultValue("500") int maxStreams) {

    /**
     * Creates the settings.
     *
     * @param pollInterval at least 100 milliseconds
     * @param overlap not negative
     * @param heartbeatInterval at least the poll interval
     * @param streamTimeout at least one second
     * @param streamsPerUser positive
     * @param maxStreams positive
     */
    public ExplorerProperties {
        if (pollInterval == null || pollInterval.compareTo(Duration.ofMillis(100)) < 0) {
            throw new IllegalArgumentException("openmetrics.explorer.poll-interval must be at least 100ms");
        }
        if (overlap == null || overlap.isNegative()) {
            throw new IllegalArgumentException("openmetrics.explorer.overlap must not be negative");
        }
        if (heartbeatInterval == null || heartbeatInterval.compareTo(pollInterval) < 0) {
            throw new IllegalArgumentException("openmetrics.explorer.heartbeat-interval must be at least the poll "
                    + "interval");
        }
        if (streamTimeout == null || streamTimeout.compareTo(Duration.ofSeconds(1)) < 0) {
            throw new IllegalArgumentException("openmetrics.explorer.stream-timeout must be at least 1s");
        }
        if (streamsPerUser < 1) {
            throw new IllegalArgumentException("openmetrics.explorer.streams-per-user must be positive");
        }
        if (maxStreams < 1) {
            throw new IllegalArgumentException("openmetrics.explorer.max-streams must be positive");
        }
    }
}
