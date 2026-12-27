package com.openmetrics.imports;

import com.openmetrics.ClickHouse;
import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.ingest.EventImports;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import javax.sql.DataSource;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * The ClickHouse side of imports: the table {@code import_staging}, partitioned by import, and the copy of a
 * validated import into {@code events}. Statements name the import as a literal: ALTER statements take no bound
 * values, and a UUID's text is only hex digits and dashes.
 */
@Component
@OnlyInRoles(Role.WORKER)
class ImportStaging {

    private static final String INSERT = "INSERT INTO import_staging (" + EventImports.COLUMNS + ") VALUES ("
            + String.join(", ", Collections.nCopies(EventImports.COLUMNS.split(",").length, "?")) + ")";

    private static final String TRACKED = "00000000-0000-0000-0000-000000000000";

    private final JdbcTemplate clickHouse;

    ImportStaging(@ClickHouse final DataSource clickHouse) {
        this.clickHouse = new JdbcTemplate(Objects.requireNonNull(clickHouse, "clickHouse must not be null"));
    }

    /** Removes an import's staged rows; nothing happens if it has none. */
    void clear(final UUID importId) {
        clickHouse.execute("ALTER TABLE import_staging DROP PARTITION " + literal(importId));
    }

    /** Stages rows of {@link EventImports#COLUMNS}. */
    void stage(final List<Object[]> rows) {
        if (!rows.isEmpty()) {
            clickHouse.batchUpdate(INSERT, rows);
        }
    }

    /** The local dates of an import's staged rows, in order. */
    List<LocalDate> stagedDays(final UUID importId) {
        return clickHouse.queryForList("SELECT DISTINCT local_date FROM import_staging WHERE import_id = "
                + literal(importId) + " ORDER BY local_date", LocalDate.class);
    }

    /**
     * Copies an import's staged rows into {@code events}. Rows an earlier attempt copied are removed first, so a
     * retried copy never adds an event twice.
     *
     * @return how many events were added
     */
    long merge(final UUID importId) {
        removeImported(importId);
        clickHouse.execute("INSERT INTO events (" + EventImports.COLUMNS + ") SELECT " + EventImports.COLUMNS
                + " FROM import_staging WHERE import_id = " + literal(importId));
        return imported(importId);
    }

    /** Removes the events an import added, if any. */
    void removeImported(final UUID importId) {
        if (imported(importId) > 0) {
            clickHouse.execute("DELETE FROM events WHERE import_id = " + literal(importId));
        }
    }

    /** The events an import added. */
    long imported(final UUID importId) {
        return Objects.requireNonNull(clickHouse.queryForObject("SELECT count() FROM events WHERE import_id = "
                + literal(importId), Long.class));
    }

    /** The first local date with tracked (not imported) events of a site's environment, or {@code null}. */
    @Nullable LocalDate firstTrackedDay(final UUID siteId, final String environment) {
        return clickHouse.queryForObject("""
                SELECT minOrNull(local_date) FROM events
                WHERE site_id = toUUID(?) AND environment = ? AND import_id = toUUID(?)""", LocalDate.class,
                siteId.toString(), environment, TRACKED);
    }

    private static String literal(final UUID id) {
        return "'" + id + "'";
    }
}
