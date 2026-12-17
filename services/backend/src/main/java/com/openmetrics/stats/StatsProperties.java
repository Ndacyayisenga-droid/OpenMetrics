package com.openmetrics.stats;

import java.time.Duration;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;

/**
 * The limits of every stats query (docs/ARCHITECTURE.md section 5.5), enforced by ClickHouse. A query over a limit
 * fails with {@code query_too_expensive} instead of slowing down the server for everyone.
 *
 * @param queryTimeout how long a query may run, in whole seconds; keep it below {@code openmetrics.clickhouse.timeout}
 *     so ClickHouse stops the query before the connection gives up on it
 * @param maxRowsToRead how many rows a query may read
 * @param maxMemoryUsage how much memory a query may use on the ClickHouse server
 */
@ConfigurationProperties("openmetrics.stats")
public record StatsProperties(
        @DefaultValue("5s") Duration queryTimeout,
        @DefaultValue("1000000000") long maxRowsToRead,
        @DefaultValue("2GB") DataSize maxMemoryUsage) {

    /**
     * Creates the settings.
     *
     * @param queryTimeout how long a query may run; at least one second
     * @param maxRowsToRead how many rows a query may read; positive
     * @param maxMemoryUsage how much memory a query may use; positive
     */
    public StatsProperties {
        Objects.requireNonNull(queryTimeout, "queryTimeout must not be null");
        Objects.requireNonNull(maxMemoryUsage, "maxMemoryUsage must not be null");
        if (queryTimeout.compareTo(Duration.ofSeconds(1)) < 0) {
            throw new IllegalArgumentException("queryTimeout must be at least one second");
        }
        if (maxRowsToRead <= 0) {
            throw new IllegalArgumentException("maxRowsToRead must be positive");
        }
        if (maxMemoryUsage.toBytes() <= 0) {
            throw new IllegalArgumentException("maxMemoryUsage must be positive");
        }
    }
}
