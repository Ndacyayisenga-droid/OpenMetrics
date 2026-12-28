package com.openmetrics;

import org.junit.jupiter.api.Tag;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.clickhouse.ClickHouseContainer;
import org.testcontainers.lifecycle.Startables;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Base class of tests that start the application: runs PostgreSQL and ClickHouse in Testcontainers
 * and points the application at them, so the Flyway migrations from {@code db/} run as on startup.
 *
 * <p>The containers start once per test run and are shared by every test class (and Spring test
 * context); Testcontainers removes them when the JVM exits. The images are the ones of the local
 * stack in {@code deploy/docker-compose.yml}: keep them in sync. Requires Docker.
 *
 * <p>Subclasses add {@code @SpringBootTest} with the web environment they need. The inherited
 * {@code integration} tag makes them run with Failsafe ({@code ./mvnw verify}), not with the unit
 * tests ({@code ./mvnw test}).
 */
@Tag("integration")
public abstract class AbstractIntegrationTest {

    /** The PostgreSQL container (database {@code openmetrics}). */
    protected static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18.7-alpine")
            .withDatabaseName("openmetrics");

    /** The ClickHouse container (database {@code openmetrics}). */
    protected static final ClickHouseContainer CLICKHOUSE =
            new ClickHouseContainer("clickhouse/clickhouse-server:26.8.64.6").withDatabaseName("openmetrics");

    static {
        Startables.deepStart(POSTGRES, CLICKHOUSE).join();
    }

    @DynamicPropertySource
    static void databases(final DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        // Spring keeps the context of every test class with its own settings, each with its own pool, and they all
        // share this container: small pools, and at most 12 cached contexts (src/test/resources/spring.properties),
        // keep them below PostgreSQL's limit of 100 connections.
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> "4");
        registry.add("openmetrics.clickhouse.url", CLICKHOUSE::getJdbcUrl);
        registry.add("openmetrics.clickhouse.username", CLICKHOUSE::getUsername);
        registry.add("openmetrics.clickhouse.password", CLICKHOUSE::getPassword);
        // The scheduled salt cleanup runs with the real clock; SaltsIntegrationTests run it with a fixed one.
        registry.add("openmetrics.privacy.salt-cleanup-interval", () -> "365d");
        // Likewise the rollup job: DailyRollupIntegrationTests runs it.
        registry.add("openmetrics.stats.rollup-interval", () -> "365d");
        // And the usage metering job: UsageMeteringIntegrationTests runs it.
        registry.add("openmetrics.usage.metering-interval", () -> "365d");
        // And the reference rates job, which would download them: FxRatesIntegrationTests runs it with a local server.
        registry.add("openmetrics.stats.fx-rates.interval", () -> "365d");
        registry.add("openmetrics.stats.fx-rates.initial-delay", () -> "365d");
        // And the retention run, which would delete expired data of the tests' sites: RetentionEnforcementIntegrationTests
        // runs it.
        registry.add("openmetrics.privacy.retention-scheduling-interval", () -> "365d");
        registry.add("openmetrics.privacy.retention-scheduling-initial-delay", () -> "365d");
        // And the export schedules: ExportsIntegrationTests runs them.
        registry.add("openmetrics.exports.schedule-interval", () -> "365d");
        // Every cached context with a server opens the Admin API's port too: a random one each (AdminServer).
        registry.add("openmetrics.admin.port", () -> "0");
    }
}
