package com.openmetrics.exports;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

/** The {@code export_schedules} table. */
@Repository
class ScheduleRepository {

    private static final String COLUMNS = "id, organization_id, site_id, created_by, dataset, format, environment, "
            + "frequency, next_run_at, last_export_id, created_at";

    private static final RowMapper<ExportSchedule> ROW = ScheduleRepository::map;

    private final JdbcTemplate jdbc;

    ScheduleRepository(final JdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
    }

    ExportSchedule insert(final UUID organizationId, final UUID siteId, final UUID createdBy, final String dataset,
            final String format, final @Nullable String environment, final String frequency, final Instant nextRunAt) {
        return Objects.requireNonNull(jdbc.queryForObject("INSERT INTO export_schedules (organization_id, site_id, "
                + "created_by, dataset, format, environment, frequency, next_run_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?) "
                + "RETURNING " + COLUMNS, ROW, organizationId, siteId, createdBy, dataset, format, environment,
                frequency, Timestamp.from(nextRunAt)));
    }

    Optional<ExportSchedule> find(final UUID id) {
        return jdbc.query("SELECT " + COLUMNS + " FROM export_schedules WHERE id = ?", ROW, id).stream().findFirst();
    }

    List<ExportSchedule> list(final UUID siteId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM export_schedules WHERE site_id = ? ORDER BY id", ROW, siteId);
    }

    /** Counts the site's schedules, locking the site's row so two requests at once cannot both pass the limit. */
    int lockAndCount(final UUID siteId) {
        jdbc.queryForList("SELECT id FROM sites WHERE id = ? FOR UPDATE", UUID.class, siteId);
        return Objects.requireNonNull(jdbc.queryForObject("SELECT count(*) FROM export_schedules WHERE site_id = ?",
                Integer.class, siteId));
    }

    boolean delete(final UUID id) {
        return jdbc.update("DELETE FROM export_schedules WHERE id = ?", id) == 1;
    }

    /**
     * Due schedules of active sites, with the site's timezone, locked until the transaction ends; schedules another
     * instance holds are skipped.
     */
    List<Due> lockDue(final Instant now, final int limit) {
        return jdbc.query("SELECT " + COLUMNS.replaceAll("(\\w+)", "x.$1") + ", s.timezone FROM export_schedules x "
                + "JOIN sites s ON s.id = x.site_id AND s.status = 'active' WHERE x.next_run_at <= ? "
                + "ORDER BY x.next_run_at LIMIT ? FOR UPDATE OF x SKIP LOCKED",
                (row, number) -> new Due(map(row, number), row.getString("timezone")), Timestamp.from(now), limit);
    }

    /**
     * A due schedule with its site's timezone.
     *
     * @param schedule the schedule
     * @param timezone the site's IANA timezone
     */
    record Due(ExportSchedule schedule, String timezone) {
    }

    /** Moves a schedule to its next run, remembering the export of this one. */
    void advance(final UUID id, final Instant nextRunAt, final @Nullable UUID lastExportId) {
        jdbc.update("UPDATE export_schedules SET next_run_at = ?, last_export_id = COALESCE(?, last_export_id) "
                + "WHERE id = ?", Timestamp.from(nextRunAt), lastExportId, id);
    }

    private static ExportSchedule map(final ResultSet row, final int number) throws SQLException {
        return new ExportSchedule(row.getObject("id", UUID.class), row.getObject("organization_id", UUID.class),
                row.getObject("site_id", UUID.class), row.getObject("created_by", UUID.class),
                row.getString("dataset"), row.getString("format"), row.getString("environment"),
                row.getString("frequency"), row.getTimestamp("next_run_at").toInstant(),
                row.getObject("last_export_id", UUID.class), row.getTimestamp("created_at").toInstant());
    }
}
