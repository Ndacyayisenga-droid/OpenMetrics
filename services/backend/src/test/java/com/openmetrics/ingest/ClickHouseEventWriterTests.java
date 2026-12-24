package com.openmetrics.ingest;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * {@link ClickHouseEventWriter} with ClickHouse down: the failure is a {@link DataAccessException}, which the
 * controller answers with {@code 503}. A stalled ClickHouse: DeliveryGuaranteeIntegrationTests.
 */
class ClickHouseEventWriterTests {

    @Test
    void shouldFailWithADataAccessExceptionWhenClickHouseIsDown() {
        // GIVEN: nothing listens on port 1
        final ClickHouseEventWriter writer = new ClickHouseEventWriter(
                new DriverManagerDataSource("jdbc:clickhouse://127.0.0.1:1/openmetrics", "default", ""));
        final Instant now = Instant.now();
        final ValidatedEvent event = new ValidatedEvent(UUID.randomUUID(), "signup", null, null, now, now, null,
                null, ValidatedEvent.Properties.NONE, false);

        // WHEN / THEN
        assertThatThrownBy(() -> writer.write(
                new EventSource(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "production", "UTC"),
                List.of(new EnrichedEvent(event, LocalDate.now(), now, 1L, PageUrls.Page.NONE,
                        PageUrls.Referrer.NONE, "direct", Locations.Location.UNKNOWN, new UserAgents.Agent("", "", "", "", "", false)))))
                .isInstanceOf(DataAccessException.class);
    }
}
