package com.openmetrics;

import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.SQLException;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The ClickHouse {@link DataSource} and the Flyway instance that migrates it from
 * {@code db/clickhouse} on startup (docs/ARCHITECTURE.md, section 8).
 *
 * <p>Both beans are {@link ClickHouse}-qualified and not default candidates, so PostgreSQL stays the
 * application's primary {@link DataSource}: Spring Boot configures it, and its Flyway migrations
 * from {@code db/postgres}, from {@code spring.datasource} and {@code spring.flyway}.
 */
@Configuration(proxyBeanMethods = false)
class ClickHouseConfiguration {

    @Bean(defaultCandidate = false)
    @ClickHouse
    DataSource clickHouseDataSource(final ClickHouseProperties properties) {
        final int timeout = Math.toIntExact(properties.timeout().toMillis());
        final TimeoutDataSource dataSource = new TimeoutDataSource(timeout);
        dataSource.setJdbcUrl(properties.url());
        dataSource.setUsername(properties.username());
        dataSource.setPassword(properties.password());
        // The pool's wait for a connection, and the driver's connect timeout (milliseconds).
        dataSource.setConnectionTimeout(timeout);
        dataSource.addDataSourceProperty("connection_timeout", Integer.toString(timeout));
        dataSource.setMaximumPoolSize(properties.maxPoolSize());
        return dataSource;
    }

    @Bean(defaultCandidate = false)
    @ClickHouse
    Flyway clickHouseFlyway(@ClickHouse final DataSource dataSource, final ClickHouseProperties properties) {
        final Flyway flyway = Flyway.configure()
                .dataSource(dataSource)
                .locations(properties.migrations().locations().toArray(String[]::new))
                .load();
        if (properties.migrations().enabled()) {
            flyway.migrate();
        }
        return flyway;
    }

    /**
     * Sets the read timeout on every connection it hands out. The driver's {@code socket_timeout} alone does not
     * last: it reports a network timeout of 0, and Hikari sets that back after checking a connection, so a stalled
     * ClickHouse would hold the request forever.
     */
    private static final class TimeoutDataSource extends HikariDataSource {

        private final int timeout;

        TimeoutDataSource(final int timeout) {
            this.timeout = timeout;
        }

        @Override
        public Connection getConnection() throws SQLException {
            final Connection connection = super.getConnection();
            connection.setNetworkTimeout(Runnable::run, timeout);
            return connection;
        }
    }
}
