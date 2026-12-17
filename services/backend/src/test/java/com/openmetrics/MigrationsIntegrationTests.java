package com.openmetrics;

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

    @Test
    void shouldFillInTheFirstEventOfEnvironmentsThatAlreadyReceivedEvents() {
        // GIVEN a schema at V13 with a site that sent events and one that did not
        final String schema = "v14_backfill";
        final JdbcTemplate jdbc = new JdbcTemplate(postgres);
        final Flyway flyway = Flyway.configure()
                .configuration(postgresFlyway.getConfiguration())
                .schemas(schema)
                .defaultSchema(schema)
                .createSchemas(true)
                .target("13")
                .load();
        try {
            flyway.migrate();
            jdbc.update("""
                    INSERT INTO v14_backfill.organizations (id, name) VALUES ('0193b9e2-0000-7000-8000-00000000000a', 'O');
                    INSERT INTO v14_backfill.sites (id, organization_id, name, timezone) VALUES
                        ('0193b9e2-0000-7000-8000-00000000000b', '0193b9e2-0000-7000-8000-00000000000a', 'Sent', 'UTC'),
                        ('0193b9e2-0000-7000-8000-00000000000c', '0193b9e2-0000-7000-8000-00000000000a', 'Quiet', 'UTC');
                    INSERT INTO v14_backfill.environments (id, site_id, name) VALUES
                        ('0193b9e2-0000-7000-8000-00000000000d', '0193b9e2-0000-7000-8000-00000000000b', 'production'),
                        ('0193b9e2-0000-7000-8000-00000000000e', '0193b9e2-0000-7000-8000-00000000000c', 'production');
                    INSERT INTO v14_backfill.observed_event_names (environment_id, event_name, first_seen_at, last_seen_at) VALUES
                        ('0193b9e2-0000-7000-8000-00000000000d', 'pageview', '2026-12-02T10:00:00Z', '2026-12-17T10:00:00Z'),
                        ('0193b9e2-0000-7000-8000-00000000000d', 'signup', '2026-12-01T09:30:00Z', '2026-12-01T09:30:00Z');
                    """);

            // WHEN
            Flyway.configure().configuration(flyway.getConfiguration()).target("14").load().migrate();

            // THEN
            assertThat(jdbc.queryForList("""
                    SELECT s.name || ': ' || coalesce(to_char(e.first_event_at AT TIME ZONE 'UTC', 'YYYY-MM-DD HH24:MI'), 'none')
                    FROM v14_backfill.environments e JOIN v14_backfill.sites s ON s.id = e.site_id ORDER BY s.name
                    """, String.class)).as("first event per site")
                    .containsExactly("Quiet: none", "Sent: 2026-12-01 09:30");
        } finally {
            jdbc.execute("DROP SCHEMA IF EXISTS v14_backfill CASCADE");
        }
    }
}
