package com.openmetrics.ingest;

import com.openmetrics.ClickHouse;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Writes diagnostics to the ClickHouse table {@code ingest_diagnostics} with one asynchronous insert per request
 * that does not wait for the flush ({@code async_insert = 1, wait_for_async_insert = 0}), so a diagnostic is
 * readable within about a second and never delays the answer. A failed insert is logged and counted in
 * {@code openmetrics.ingest.diagnostics.dropped}, never thrown.
 */
@Component
class ClickHouseDiagnosticsWriter implements DiagnosticsWriter {

    static final String INSERT = """
            INSERT INTO ingest_diagnostics (id, site_id, environment, received_at, outcome, code, event_index,
                event_id, event_name, pointer, detail, payload)
            SETTINGS async_insert = 1, wait_for_async_insert = 0
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """;

    private static final Logger LOG = LoggerFactory.getLogger(ClickHouseDiagnosticsWriter.class);

    private final JdbcTemplate clickHouse;

    private final Counter dropped;

    ClickHouseDiagnosticsWriter(@ClickHouse final DataSource clickHouse, final MeterRegistry meters) {
        this.clickHouse = new JdbcTemplate(Objects.requireNonNull(clickHouse, "clickHouse must not be null"));
        this.dropped = Counter.builder("openmetrics.ingest.diagnostics.dropped")
                .description("Diagnostics of rejected or warned events that could not be recorded")
                .register(Objects.requireNonNull(meters, "meters must not be null"));
    }

    @Override
    public void write(final EventSource source, final Instant receivedAt, final List<Diagnostic> diagnostics) {
        Objects.requireNonNull(source, "source must not be null");
        Objects.requireNonNull(receivedAt, "receivedAt must not be null");
        Objects.requireNonNull(diagnostics, "diagnostics must not be null");
        if (diagnostics.isEmpty()) {
            return;
        }
        try {
            clickHouse.batchUpdate(INSERT, diagnostics.stream().map(diagnostic -> new Object[] {
                UUID.randomUUID(), source.siteId(), source.environment(), receivedAt,
                diagnostic.rejected() ? "rejected" : "warned", diagnostic.issue().code(), diagnostic.issue().index(),
                diagnostic.eventId(), diagnostic.eventName(), diagnostic.issue().pointer(), diagnostic.issue().detail(),
                diagnostic.payload()
            }).toList());
        } catch (final DataAccessException exception) {
            dropped.increment(diagnostics.size());
            LOG.warn("Diagnostics of {} events could not be recorded", diagnostics.size(), exception);
        }
    }
}
