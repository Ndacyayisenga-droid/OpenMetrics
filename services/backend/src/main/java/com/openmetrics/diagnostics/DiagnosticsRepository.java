package com.openmetrics.diagnostics;

import com.openmetrics.ClickHouse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import javax.sql.DataSource;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Reads the ClickHouse table {@code ingest_diagnostics}, newest first. The caller passes the start of the retention
 * period ({@link #RETENTION}), so rows that expired are left out even before the TTL drops their partition.
 */
@Repository
class DiagnosticsRepository {

    /** How long diagnostics are kept (the table's TTL). */
    static final Duration RETENTION = Duration.ofDays(14);

    private final JdbcTemplate clickHouse;

    DiagnosticsRepository(@ClickHouse final DataSource clickHouse) {
        this.clickHouse = new JdbcTemplate(Objects.requireNonNull(clickHouse, "clickHouse must not be null"));
    }

    /**
     * Lists diagnostics of one environment, newest first.
     *
     * @param siteId the site
     * @param filter the environment and the optional filters
     * @param afterId the last row of the previous page, or {@code null} for the first page; a row that has expired
     *     gives an empty page
     * @param limit the most rows to return
     * @param since the oldest receive time listed
     * @return the rows
     */
    List<StoredDiagnostic> list(final UUID siteId, final Filter filter, final @Nullable UUID afterId,
            final int limit, final Instant since) {
        final StringBuilder sql = new StringBuilder("""
                SELECT toString(id) AS id_text, toUnixTimestamp64Milli(received_at) AS received_ms, environment,
                       toString(outcome) AS outcome_text, code, event_index, event_id, event_name, pointer, detail, payload
                FROM ingest_diagnostics
                WHERE site_id = toUUID(?) AND environment = ?
                  AND received_at >= fromUnixTimestamp64Milli(?)
                """);
        final List<Object> arguments = new ArrayList<>(List.of(siteId.toString(), filter.environment(),
                since.toEpochMilli()));
        if (filter.outcome() != null) {
            sql.append(" AND outcome = ?");
            arguments.add(filter.outcome());
        }
        if (filter.code() != null) {
            sql.append(" AND code = ?");
            arguments.add(filter.code());
        }
        if (filter.eventName() != null) {
            sql.append(" AND event_name = ?");
            arguments.add(filter.eventName());
        }
        if (afterId != null) {
            // An expired or unknown row gives the default tuple, which nothing sorts before: an empty page.
            sql.append("""
                     AND (received_at, id) < (SELECT received_at, id FROM ingest_diagnostics
                                              WHERE site_id = toUUID(?) AND id = toUUID(?) LIMIT 1)""");
            arguments.add(siteId.toString());
            arguments.add(afterId.toString());
        }
        sql.append(" ORDER BY received_at DESC, id DESC LIMIT ?");
        arguments.add(limit);
        return clickHouse.query(sql.toString(), (row, rowNumber) -> new StoredDiagnostic(
                UUID.fromString(row.getString("id_text")), Instant.ofEpochMilli(row.getLong("received_ms")),
                row.getString("environment"), row.getString("outcome_text"), row.getString("code"),
                row.getInt("event_index"), row.getString("event_id"), row.getString("event_name"),
                row.getString("pointer"), row.getString("detail"), row.getString("payload")), arguments.toArray());
    }

    /**
     * What to list.
     *
     * @param environment the environment
     * @param outcome {@code rejected} or {@code warned}, or {@code null} for both
     * @param code only this reason code, or {@code null}
     * @param eventName only this event name, or {@code null}
     */
    record Filter(String environment, @Nullable String outcome, @Nullable String code, @Nullable String eventName) {

        Filter {
            Objects.requireNonNull(environment, "environment must not be null");
        }
    }

    /**
     * One row of {@code ingest_diagnostics}.
     *
     * @param id the row's ID
     * @param receivedAt when the request was received
     * @param environment the environment
     * @param outcome {@code rejected} or {@code warned}
     * @param code the reason code
     * @param eventIndex the event's position in its request
     * @param eventId the event ID as sent, or {@code null}
     * @param eventName the event name as sent, or {@code null}
     * @param pointer the JSON Pointer, or {@code null}
     * @param detail the detail, or {@code null}
     * @param payload the event as sent, cleaned and cut
     */
    record StoredDiagnostic(UUID id, Instant receivedAt, String environment, String outcome, String code,
            int eventIndex, @Nullable String eventId, @Nullable String eventName, @Nullable String pointer,
            @Nullable String detail, String payload) {
    }
}
