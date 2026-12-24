package com.openmetrics.ingest;

import com.openmetrics.ClickHouse;
import java.math.BigInteger;
import java.util.List;
import java.util.Objects;
import javax.sql.DataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Writes events to the ClickHouse table {@code events} (docs/ARCHITECTURE.md sections 7.3 and 8.2, ADR 005): one
 * asynchronous insert per request that waits until ClickHouse has written the buffered batch
 * ({@code async_insert = 1, wait_for_async_insert = 1}), so {@link #write} returns only once the events are stored.
 * It never buffers in memory; a failure is thrown as a {@link org.springframework.dao.DataAccessException}, and the
 * request is then answered {@code 503}.
 */
@Component
class ClickHouseEventWriter implements EventWriter {

    static final String INSERT = """
            INSERT INTO events (site_id, environment, local_date, timestamp, received_at, event_id, name, visitor_id,
                hostname, pathname, referrer_host, referrer_path, channel,
                utm_source, utm_medium, utm_campaign, utm_term, utm_content, country_code, region, city,
                browser, browser_version, os, os_version, device_type,
                props_string, props_number, props_bool, props_array, props_null,
                revenue_amount, revenue_currency, schema_version, validation_status, is_bot, ingest_version)
            SETTINGS async_insert = 1, wait_for_async_insert = 1
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?,
                    ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """;

    /** The version of the backend, stored with each row for debugging and reprocessing. */
    private static final String VERSION = Objects.requireNonNullElse(
            ClickHouseEventWriter.class.getPackage().getImplementationVersion(), "dev");

    private final JdbcTemplate clickHouse;

    ClickHouseEventWriter(@ClickHouse final DataSource clickHouse) {
        this.clickHouse = new JdbcTemplate(Objects.requireNonNull(clickHouse, "clickHouse must not be null"));
    }

    @Override
    public void write(final EventSource source, final List<EnrichedEvent> events) {
        Objects.requireNonNull(source, "source must not be null");
        Objects.requireNonNull(events, "events must not be null");
        if (events.isEmpty()) {
            return;
        }
        clickHouse.batchUpdate(INSERT, events.stream().map(enriched -> row(source, enriched)).toList());
    }

    private static Object[] row(final EventSource source, final EnrichedEvent enriched) {
        final ValidatedEvent event = enriched.event();
        final ValidatedEvent.Properties properties = event.properties();
        final ValidatedEvent.Revenue revenue = event.revenue();
        final UserAgents.Agent agent = enriched.agent();
        return new Object[] {
            source.siteId(), source.environment(), enriched.localDate(), enriched.timestamp(), event.receivedAt(),
            event.eventId(), event.name(), new BigInteger(Long.toUnsignedString(enriched.visitorId())),
            enriched.page().hostname(), enriched.page().pathname(), enriched.referrer().host(),
            enriched.referrer().path(), enriched.channel(),
            enriched.page().utm().source(), enriched.page().utm().medium(), enriched.page().utm().campaign(),
            enriched.page().utm().term(), enriched.page().utm().content(), enriched.location().countryCode(),
            enriched.location().region(), enriched.location().city(),
            agent.browser(), agent.browserVersion(), agent.os(), agent.osVersion(), agent.deviceType(),
            properties.strings(), properties.numbers(), properties.booleans(), properties.arrays(), properties.nulls(),
            revenue == null ? null : revenue.amount(), revenue == null ? "" : revenue.currency(),
            event.schemaVersion(), event.warned() ? "warned" : "unvalidated", agent.bot(), VERSION
        };
    }
}
