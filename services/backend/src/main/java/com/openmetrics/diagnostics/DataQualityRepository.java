package com.openmetrics.diagnostics;

import com.openmetrics.ClickHouse;
import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import java.sql.Date;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import javax.sql.DataSource;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Reads what the data-quality view counts (docs/ARCHITECTURE.md feature D10): the stored events and their further
 * copies per event name from the ClickHouse table {@code events}, the diagnostics per event name, outcome and reason
 * code from {@code ingest_diagnostics}, and the metered rows of the usage ledger {@code usage_daily}, which the usage
 * module's metering job writes (read-only here).
 */
@Repository
@OnlyInRoles(Role.APP)
class DataQualityRepository {

    private final JdbcTemplate clickHouse;

    private final JdbcTemplate jdbc;

    DataQualityRepository(@ClickHouse final DataSource clickHouse, final JdbcTemplate jdbc) {
        this.clickHouse = new JdbcTemplate(Objects.requireNonNull(clickHouse, "clickHouse must not be null"));
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
    }

    /**
     * The events of one environment received since the start of a UTC day, bots left out, per event name.
     *
     * @param siteId the site
     * @param environment the environment
     * @param from the first UTC day
     * @return per name the distinct event IDs and the further copies
     */
    List<Stored> stored(final UUID siteId, final String environment, final LocalDate from) {
        // Local dates are within a day of the UTC day of receipt; they narrow the parts that are read.
        return clickHouse.query("""
                SELECT name, uniqExact(event_id) AS distinct_events, count() AS copies
                FROM events
                WHERE site_id = toUUID(?) AND environment = ? AND NOT is_bot
                  AND local_date >= toDate(?) - 1
                  AND received_at >= toDateTime64(toDate(?), 3, 'UTC')
                GROUP BY name
                """, (row, number) -> {
            final long distinct = row.getLong("distinct_events");
            return new Stored(row.getString("name"), distinct, row.getLong("copies") - distinct);
        }, siteId.toString(), environment, from.toString(), from.toString());
    }

    /**
     * The diagnostics of one environment received since a time, per event name, outcome and reason code.
     *
     * @param siteId the site
     * @param environment the environment
     * @param since the oldest receive time counted
     * @return the counts
     */
    List<Diagnosed> diagnosed(final UUID siteId, final String environment, final Instant since) {
        return clickHouse.query("""
                SELECT event_name, toString(outcome) AS outcome_text, code, count() AS diagnostics
                FROM ingest_diagnostics
                WHERE site_id = toUUID(?) AND environment = ? AND received_at >= fromUnixTimestamp64Milli(?)
                GROUP BY event_name, outcome, code
                """, (row, number) -> new Diagnosed(row.getString("event_name"), row.getString("outcome_text"),
                row.getString("code"), row.getLong("diagnostics")), siteId.toString(), environment,
                since.toEpochMilli());
    }

    /**
     * The usage ledger's metered rows of one environment, oldest first.
     *
     * @param siteId the site
     * @param environment the environment
     * @param from the first UTC day
     * @param through the last UTC day
     * @return the rows
     */
    List<Metered> metered(final UUID siteId, final String environment, final LocalDate from,
            final LocalDate through) {
        return jdbc.query("""
                SELECT day, billable_events, duplicate_events, rejected_events FROM usage_daily
                WHERE site_id = ? AND environment = ? AND kind = 'metered' AND day BETWEEN ? AND ?
                ORDER BY day
                """, (row, number) -> new Metered(row.getObject(1, LocalDate.class), row.getLong(2), row.getLong(3),
                row.getLong(4)), siteId, environment, Date.valueOf(from), Date.valueOf(through));
    }

    /**
     * The events of one environment per local date and local hour of receipt, bots left out.
     *
     * @param siteId the site
     * @param environment the environment
     * @param timezone the site's timezone, a valid IANA name
     * @param from the first local date
     * @return the counts of the hours that have events
     */
    List<Hourly> hourly(final UUID siteId, final String environment, final String timezone, final LocalDate from) {
        return clickHouse.query("""
                SELECT local_date, toHour(received_at, ?) AS local_hour, count() AS hour_events
                FROM events
                WHERE site_id = toUUID(?) AND environment = ? AND NOT is_bot AND local_date >= toDate(?)
                GROUP BY local_date, local_hour
                """, (row, number) -> new Hourly(row.getObject("local_date", LocalDate.class),
                row.getInt("local_hour"), row.getLong("hour_events")), timezone, siteId.toString(), environment,
                from.toString());
    }

    /** The start of a UTC day. */
    static Instant startOf(final LocalDate day) {
        return day.atStartOfDay(ZoneOffset.UTC).toInstant();
    }

    /**
     * The stored events of one name.
     *
     * @param eventName the name
     * @param distinct the distinct event IDs
     * @param duplicates the further copies
     */
    record Stored(String eventName, long distinct, long duplicates) {
    }

    /**
     * The diagnostics of one name, outcome and reason code.
     *
     * @param eventName the name as sent, or {@code null} if it was not a string
     * @param outcome {@code rejected} or {@code warned}
     * @param code the reason code
     * @param count the diagnostics
     */
    record Diagnosed(@Nullable String eventName, String outcome, String code, long count) {
    }

    /**
     * The events of one local hour.
     *
     * @param day the local date
     * @param hour the local hour of receipt, 0 to 23
     * @param events the events
     */
    record Hourly(LocalDate day, int hour, long events) {
    }

    /**
     * A metered row of the usage ledger.
     *
     * @param day the UTC day
     * @param billable the billable events
     * @param duplicates the duplicate events
     * @param rejected the rejected events
     */
    record Metered(LocalDate day, long billable, long duplicates, long rejected) {
    }
}
