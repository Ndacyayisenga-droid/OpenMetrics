package com.openmetrics.exports;

import com.openmetrics.storage.ObjectStorage;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * The ClickHouse statements of an export. Values become literals: {@code INSERT INTO FUNCTION} takes no bound
 * parameters. Every value is a UUID, a date, a checked environment name or the storage settings, escaped as string
 * literals. Maps and arrays become JSON text, the same in both formats, so a CSV file needs no ClickHouse-specific
 * parsing.
 */
final class ExportQueries {

    /** The columns of an events export, in file order. */
    static final String EVENT_COLUMNS = """
            event_id, environment, timestamp, received_at, local_date, name, visitor_id, hostname, pathname,
            referrer_host, referrer_path, channel, utm_source, utm_medium, utm_campaign, utm_term, utm_content,
            country_code, region, city, browser, browser_version, os, os_version, device_type,
            toJSONString(props_string) AS props_string, toJSONString(props_number) AS props_number,
            toJSONString(props_bool) AS props_bool, toJSONString(props_array) AS props_array,
            toJSONString(props_null) AS props_null, revenue_amount, revenue_currency, schema_version,
            toString(validation_status) AS validation_status, is_bot""";

    /** The columns of a sessions export, in file order. */
    static final String SESSION_COLUMNS = """
            environment, local_date, visitor_id, started_at, ended_at, events, pageviews, hostname, entry_page, exit_page,
            referrer_host, referrer_path, channel, utm_source, utm_medium, utm_campaign, utm_term, utm_content,
            country_code, browser, os, device_type""";

    private ExportQueries() {
    }

    /** The rows of an export, in a stable order. */
    static String select(final ExportJob export) {
        final boolean events = "events".equals(export.dataset());
        return "SELECT " + (events ? EVENT_COLUMNS : SESSION_COLUMNS) + " FROM " + (events ? "events" : "sessions")
                + " WHERE " + where(export.siteId(), export.environment(), export.from(), export.to())
                + " ORDER BY " + (events ? "timestamp, event_id" : "started_at, visitor_id");
    }

    /** How many rows an export would have. */
    static String count(final ExportJob export) {
        return "SELECT count() FROM " + ("events".equals(export.dataset()) ? "events" : "sessions") + " WHERE "
                + where(export.siteId(), export.environment(), export.from(), export.to());
    }

    /** Writes the rows to object storage, replacing a file a failed attempt left. */
    static String insert(final ExportJob export, final ObjectStorage.Target target) {
        return "INSERT INTO FUNCTION s3(" + string(target.url()) + ", " + string(target.accessKeyId()) + ", "
                + string(target.secretAccessKey()) + ", " + ("csv".equals(export.format()) ? "'CSVWithNames'" : "'Parquet'")
                + ") " + select(export) + " SETTINGS s3_truncate_on_insert = 1";
    }

    private static String where(final UUID siteId, final @Nullable String environment, final LocalDate from,
            final LocalDate to) {
        return "site_id = toUUID(" + string(siteId.toString()) + ") AND local_date BETWEEN toDate("
                + string(from.toString()) + ") AND toDate(" + string(to.toString()) + ")"
                + (environment == null ? "" : " AND environment = " + string(environment));
    }

    /** A quoted ClickHouse string literal. */
    static String string(final String value) {
        Objects.requireNonNull(value, "value must not be null");
        return "'" + value.replace("\\", "\\\\").replace("'", "\\'") + "'";
    }
}
