package com.openmetrics.explorer;

import com.openmetrics.ClickHouse;
import com.openmetrics.api.model.ExplorerEvent;
import com.openmetrics.api.model.ExplorerEventRevenue;
import com.openmetrics.api.model.ExplorerEventUtm;
import com.openmetrics.api.model.ExplorerUrlPart;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import javax.sql.DataSource;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads raw events from the ClickHouse table {@code events} by their receive time.
 *
 * <p>The table is sorted by site, environment, local date and name, so every query also bounds the local date: an
 * event's local date is that of its own timestamp in the site's timezone, which is at most 7 days before it was
 * received (server events, section 7.1) and within 14 hours of UTC, so 8 days before the earliest receive date asked
 * for covers every match.
 */
@Repository
class ExplorerRepository {

    /** How far back the Explorer lists events, by receive time. */
    static final Duration WINDOW = Duration.ofDays(7);

    /** Days before the earliest receive date that an event's local date may lie. */
    private static final int LOCAL_DATE_DAYS_BEFORE = 8;

    private static final String COLUMNS = """
            SELECT toString(event_id) AS event_id_text, name, environment,
                   toUnixTimestamp64Milli(timestamp) AS timestamp_ms, toUnixTimestamp64Milli(received_at) AS received_ms,
                   hostname, pathname, referrer_host, referrer_path, channel,
                   utm_source, utm_medium, utm_campaign, utm_term, utm_content,
                   country_code, region, city, browser, browser_version, os, os_version, device_type, is_bot,
                   toJSONString(props_string) AS props_string_json, toJSONString(props_number) AS props_number_json,
                   toJSONString(props_bool) AS props_bool_json, toJSONString(props_array) AS props_array_json,
                   toJSONString(props_null) AS props_null_json,
                   toString(revenue_amount) AS revenue_amount_text, revenue_currency, schema_version,
                   toString(validation_status) AS validation_status_text
            FROM events
            WHERE site_id = toUUID(?) AND environment = ?
              AND local_date >= toDate(fromUnixTimestamp64Milli(?)) - %d
            """.formatted(LOCAL_DATE_DAYS_BEFORE);

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final JdbcTemplate clickHouse;

    ExplorerRepository(@ClickHouse final DataSource clickHouse) {
        this.clickHouse = new JdbcTemplate(Objects.requireNonNull(clickHouse, "clickHouse must not be null"));
    }

    /**
     * Lists events of one environment, newest first by receive time.
     *
     * @param siteId the site
     * @param environment the environment
     * @param eventName only events with this name, or {@code null}
     * @param after the position of the last event of the previous page, or {@code null} for the first page
     * @param since the oldest receive time listed
     * @param limit the most events to return
     * @return the events
     */
    List<StoredEvent> list(final UUID siteId, final String environment, final @Nullable String eventName,
            final @Nullable ExplorerCursor after, final Instant since, final int limit) {
        final StringBuilder sql = new StringBuilder(COLUMNS).append(" AND received_at >= fromUnixTimestamp64Milli(?)");
        final List<Object> arguments = new ArrayList<>(List.of(siteId.toString(), environment, since.toEpochMilli(),
                since.toEpochMilli()));
        if (eventName != null) {
            sql.append(" AND name = ?");
            arguments.add(eventName);
        }
        if (after != null) {
            sql.append(" AND (received_at, event_id) < (fromUnixTimestamp64Milli(?), toUUID(?))");
            arguments.add(after.receivedAt().toEpochMilli());
            arguments.add(after.eventId().toString());
        }
        sql.append(" ORDER BY received_at DESC, event_id DESC LIMIT ?");
        arguments.add(limit);
        return clickHouse.query(sql.toString(), (row, number) -> event(row), arguments.toArray());
    }

    /**
     * Lists the events of one environment received after a time, oldest first: the feed's poll.
     *
     * @param siteId the site
     * @param environment the environment
     * @param after the receive time the events must be after
     * @param limit the most events to return
     * @return the events
     */
    List<StoredEvent> receivedAfter(final UUID siteId, final String environment, final Instant after,
            final int limit) {
        return clickHouse.query(COLUMNS + """
                 AND received_at > fromUnixTimestamp64Milli(?)
                ORDER BY received_at, event_id LIMIT ?""", (row, number) -> event(row), siteId.toString(),
                environment, after.toEpochMilli(), after.toEpochMilli(), limit);
    }

    private static StoredEvent event(final ResultSet row) throws SQLException {
        final String amount = row.getString("revenue_amount_text");
        final long schemaVersion = row.getLong("schema_version");
        final boolean noSchemaVersion = row.wasNull();
        final ExplorerEvent event = new ExplorerEvent(
                UUID.fromString(row.getString("event_id_text")),
                row.getString("name"),
                row.getString("environment"),
                Instant.ofEpochMilli(row.getLong("timestamp_ms")).atOffset(ZoneOffset.UTC),
                Instant.ofEpochMilli(row.getLong("received_ms")).atOffset(ZoneOffset.UTC),
                new ExplorerUrlPart(row.getString("hostname"), row.getString("pathname")),
                new ExplorerUrlPart(row.getString("referrer_host"), row.getString("referrer_path")),
                row.getString("channel"),
                new ExplorerEventUtm(row.getString("utm_source"), row.getString("utm_medium"),
                        row.getString("utm_campaign"), row.getString("utm_term"), row.getString("utm_content")),
                row.getString("country_code"),
                row.getString("region"),
                row.getString("city"),
                row.getString("browser"),
                row.getString("browser_version"),
                row.getString("os"),
                row.getString("os_version"),
                row.getString("device_type"),
                row.getBoolean("is_bot"),
                properties(row),
                amount == null || amount.isEmpty() || "\\N".equals(amount) ? null
                        : new ExplorerEventRevenue(amount, row.getString("revenue_currency")),
                noSchemaVersion ? null : schemaVersion,
                ExplorerEvent.ValidationStatusEnum.fromValue(row.getString("validation_status_text")));
        return new StoredEvent(event, Instant.ofEpochMilli(row.getLong("received_ms")));
    }

    /** The properties as one map of dotted paths, in the order: strings, numbers, booleans, arrays, nulls. */
    private static Map<String, Object> properties(final ResultSet row) throws SQLException {
        final Map<String, Object> properties = new LinkedHashMap<>();
        for (final String column : List.of("props_string_json", "props_number_json", "props_bool_json",
                "props_array_json")) {
            final JsonNode values = JSON.readTree(row.getString(column));
            for (final Map.Entry<String, JsonNode> entry : values.properties()) {
                properties.put(entry.getKey(), JSON.treeToValue(entry.getValue(), Object.class));
            }
        }
        for (final JsonNode name : JSON.readTree(row.getString("props_null_json"))) {
            properties.put(name.asString(), null);
        }
        return properties;
    }

    /**
     * An event as the Explorer returns it, with its receive time for paging and polling.
     *
     * @param event the event
     * @param receivedAt when it was received, to the millisecond
     */
    record StoredEvent(ExplorerEvent event, Instant receivedAt) {

        StoredEvent {
            Objects.requireNonNull(event, "event must not be null");
            Objects.requireNonNull(receivedAt, "receivedAt must not be null");
        }
    }
}
