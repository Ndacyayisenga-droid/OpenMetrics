package com.openelements.openmetrics;

import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.springframework.boot.jdbc.DataSourceBuilder;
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
        return DataSourceBuilder.create()
                .url(properties.url())
                .username(properties.username())
                .password(properties.password())
                .build();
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
}
