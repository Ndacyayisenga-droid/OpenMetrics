package com.openmetrics;

import static org.assertj.core.api.Assertions.assertThat;

import com.zaxxer.hikari.HikariDataSource;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

class ClickHouseConfigurationTests {

    @Test
    void shouldOpenAsManyConnectionsAsConfigured() throws Exception {
        // GIVEN
        final ClickHouseProperties properties = new ClickHouseProperties("jdbc:clickhouse://localhost:8123/openmetrics",
                "openmetrics", "secret", Duration.ofSeconds(2), 80,
                new ClickHouseProperties.Migrations(true, List.of("classpath:db/clickhouse")));

        // WHEN
        try (HikariDataSource dataSource = (HikariDataSource) new ClickHouseConfiguration()
                .clickHouseDataSource(properties)) {

            // THEN
            assertThat(dataSource.getMaximumPoolSize()).as("maximum pool size").isEqualTo(80);
            assertThat(dataSource.getConnectionTimeout()).as("connection timeout").isEqualTo(2000);
        }
    }
}
