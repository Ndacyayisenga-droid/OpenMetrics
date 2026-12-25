package com.openmetrics.ingest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import tools.jackson.databind.json.JsonMapper;

class ClickHouseDiagnosticsWriterTests {

    private static final EventSource SOURCE = new EventSource(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
            "production", "UTC");

    @Test
    void shouldNeverThrowAndCountDiagnosticsItCouldNotRecord() {
        // GIVEN: a database that cannot be reached
        final SimpleMeterRegistry meters = new SimpleMeterRegistry();
        final ClickHouseDiagnosticsWriter writer = new ClickHouseDiagnosticsWriter(
                new DriverManagerDataSource("jdbc:unreachable:diagnostics"), meters);
        final Diagnostic diagnostic = Diagnostic.of(true, new EventIssueDTO(0, null, "invalid_event_id", null, null),
                JsonMapper.builder().build().readTree("{}"));

        // WHEN / THEN
        assertThatCode(() -> writer.write(SOURCE, Instant.now(), List.of(diagnostic, diagnostic)))
                .doesNotThrowAnyException();
        assertThat(meters.counter("openmetrics.ingest.diagnostics.dropped").count()).isEqualTo(2.0);
    }

    @Test
    void shouldDoNothingWithoutDiagnostics() {
        // GIVEN
        final SimpleMeterRegistry meters = new SimpleMeterRegistry();
        final ClickHouseDiagnosticsWriter writer = new ClickHouseDiagnosticsWriter(
                new DriverManagerDataSource("jdbc:unreachable:diagnostics"), meters);

        // WHEN
        writer.write(SOURCE, Instant.now(), List.of());

        // THEN
        assertThat(meters.counter("openmetrics.ingest.diagnostics.dropped").count()).isZero();
    }
}
