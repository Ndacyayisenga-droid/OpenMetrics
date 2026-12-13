package com.openelements.openmetrics;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

/** Proves that the Flyway migrations of both databases ({@code db/postgres}, {@code db/clickhouse}) run on startup. */
@SpringBootTest
class MigrationsIntegrationTests extends AbstractIntegrationTest {

    @Autowired
    private DataSource postgres;

    @Autowired
    @ClickHouse
    private DataSource clickHouse;

    @Autowired
    private Flyway postgresFlyway;

    @Autowired
    @ClickHouse
    private Flyway clickHouseFlyway;

    @Test
    void shouldUsePostgresAsThePrimaryDatabase() {
        // WHEN
        final String product = new JdbcTemplate(postgres).queryForObject("SELECT version()", String.class);

        // THEN
        assertThat(product).as("primary database").startsWith("PostgreSQL 18");
    }

    @Test
    void shouldApplyThePostgresMigrations() {
        // WHEN
        final List<Map<String, Object>> history = new JdbcTemplate(postgres).queryForList(
                "SELECT version, script, success FROM flyway_schema_history WHERE version IS NOT NULL ORDER BY installed_rank");

        // THEN
        assertThat(history).as("PostgreSQL schema history").isNotEmpty();
        assertThat(history.getFirst()).as("first PostgreSQL migration")
                .containsEntry("version", "1")
                .containsEntry("script", "V1__baseline.sql")
                .containsEntry("success", true);
        assertThat(postgresFlyway.info().pending()).as("pending PostgreSQL migrations").isEmpty();
    }

    @Test
    void shouldApplyTheClickHouseMigrations() {
        // WHEN
        final List<Map<String, Object>> history = new JdbcTemplate(clickHouse).queryForList(
                "SELECT version, script, success FROM flyway_schema_history WHERE version != '' ORDER BY installed_rank");

        // THEN
        assertThat(history).as("ClickHouse schema history").isNotEmpty();
        assertThat(history.getFirst()).as("first ClickHouse migration")
                .containsEntry("version", "1")
                .containsEntry("script", "V1__baseline.sql");
        assertThat(history.getFirst().get("success")).as("first ClickHouse migration succeeded")
                .isIn(true, 1, (short) 1, (byte) 1, 1L);
        assertThat(clickHouseFlyway.info().pending()).as("pending ClickHouse migrations").isEmpty();
    }
}
