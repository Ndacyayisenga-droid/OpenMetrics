package com.openmetrics;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Connection to ClickHouse, bound from {@code openmetrics.clickhouse} (environment variables
 * {@code OPENMETRICS_CLICKHOUSE_URL}, {@code ..._USERNAME}, {@code ..._PASSWORD}).
 *
 * @param url the JDBC URL, for example {@code jdbc:clickhouse://localhost:8123/openmetrics}
 * @param username the user
 * @param password the password
 * @param timeout how long to wait for a connection and for an answer; an unreachable or stalled ClickHouse then
 *     fails requests (ingest answers {@code 503}) instead of holding them
 * @param migrations the Flyway migrations of the ClickHouse schema
 */
@ConfigurationProperties("openmetrics.clickhouse")
public record ClickHouseProperties(String url, String username, String password,
        @DefaultValue("10s") Duration timeout, @DefaultValue Migrations migrations) {

    /**
     * Creates the settings.
     *
     * @param url the JDBC URL
     * @param username the user
     * @param password the password
     * @param timeout the connection and read timeout; positive
     * @param migrations the Flyway migrations
     */
    public ClickHouseProperties {
        Objects.requireNonNull(url, "url must not be null");
        Objects.requireNonNull(username, "username must not be null");
        Objects.requireNonNull(password, "password must not be null");
        Objects.requireNonNull(timeout, "timeout must not be null");
        if (timeout.isNegative() || timeout.isZero()) {
            throw new IllegalArgumentException("timeout must be positive");
        }
        Objects.requireNonNull(migrations, "migrations must not be null");
    }

    /**
     * The Flyway migrations of the ClickHouse schema.
     *
     * @param enabled whether they run on startup
     * @param locations where they are; {@code classpath:db/clickhouse} by default
     */
    public record Migrations(@DefaultValue("true") boolean enabled,
            @DefaultValue("classpath:db/clickhouse") List<String> locations) {

        /**
         * Creates the settings.
         *
         * @param enabled whether the migrations run on startup
         * @param locations where they are
         */
        public Migrations {
            locations = List.copyOf(locations);
        }
    }

    @Override
    public String toString() {
        return "ClickHouseProperties[url=" + url + ", username=" + username + ", timeout=" + timeout
                + ", migrations=" + migrations + "]";
    }
}
