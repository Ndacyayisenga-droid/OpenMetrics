package com.openmetrics.imports;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/** The {@code import_jobs} table. Status changes only move forward, from the state they expect. */
@Repository
class ImportRepository {

    private static final String COLUMNS = """
            id, organization_id, site_id, requested_by, source, environment, file_name, size_bytes, status, error,
            error_detail, rows, imported_rows, row_errors, row_error_count, first_date, last_date, created_at,
            upload_expires_at, finished_at""";

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final RowMapper<ImportJob> ROW = ImportRepository::map;

    private final JdbcTemplate jdbc;

    ImportRepository(final JdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
    }

    /** Creates an import awaiting its upload. */
    ImportJob insert(final UUID organizationId, final UUID siteId, final UUID requestedBy, final String source,
            final String environment, final String fileName, final long sizeBytes, final Instant uploadExpiresAt) {
        return Objects.requireNonNull(jdbc.queryForObject("""
                INSERT INTO import_jobs (organization_id, site_id, requested_by, source, environment, file_name,
                                         size_bytes, upload_expires_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                RETURNING""" + " " + COLUMNS, ROW, organizationId, siteId, requestedBy, source, environment, fileName,
                sizeBytes, Timestamp.from(uploadExpiresAt)));
    }

    Optional<ImportJob> find(final UUID id) {
        return jdbc.query("SELECT " + COLUMNS + " FROM import_jobs WHERE id = ?", ROW, id).stream().findFirst();
    }

    /** Reads an import and locks its row until the transaction ends. */
    Optional<ImportJob> lock(final UUID id) {
        return jdbc.query("SELECT " + COLUMNS + " FROM import_jobs WHERE id = ? FOR UPDATE", ROW, id).stream()
                .findFirst();
    }

    /** A site's imports, newest first. */
    List<ImportJob> page(final UUID siteId, final @Nullable UUID afterId, final int limit) {
        return jdbc.query("SELECT " + COLUMNS + " " + """
                FROM import_jobs
                WHERE site_id = ? AND (?::uuid IS NULL OR id < ?)
                ORDER BY id DESC
                LIMIT ?""", ROW, siteId, afterId, afterId, limit);
    }

    /**
     * Counts the organization's open imports, locking the organization's row until the transaction ends, so two
     * requests at once cannot both pass the limit.
     */
    int lockAndCountOpen(final UUID organizationId) {
        jdbc.queryForList("SELECT id FROM organizations WHERE id = ? FOR UPDATE", UUID.class, organizationId);
        return Objects.requireNonNull(jdbc.queryForObject("""
                SELECT count(*) FROM import_jobs
                WHERE organization_id = ? AND status IN ('awaiting_upload', 'queued', 'running')""",
                Integer.class, organizationId));
    }

    /** Queues an import awaiting its upload; {@code false} if it no longer awaits it. */
    boolean queue(final UUID id) {
        return jdbc.update("UPDATE import_jobs SET status = 'queued' WHERE id = ? AND status = 'awaiting_upload'",
                id) == 1;
    }

    /** Moves a queued import to running; {@code false} if it is no longer queued or running. */
    boolean start(final UUID id) {
        return jdbc.update("UPDATE import_jobs SET status = 'running' WHERE id = ? AND status IN ('queued', 'running')",
                id) == 1;
    }

    /** Records a running import's success; {@code false} if it is no longer running. */
    boolean succeed(final UUID id, final long rows, final long importedRows, final LocalDate firstDate,
            final LocalDate lastDate, final Instant now) {
        return jdbc.update("""
                UPDATE import_jobs SET status = 'succeeded', rows = ?, imported_rows = ?, first_date = ?, last_date = ?,
                                       finished_at = ?
                WHERE id = ? AND status = 'running'""", rows, importedRows, firstDate, lastDate, Timestamp.from(now),
                id) == 1;
    }

    /** Fails a queued or running import; {@code false} if it is no longer either. */
    boolean fail(final UUID id, final String error, final String detail, final @Nullable Long rows,
            final List<ImportJob.RowError> rowErrors, final long rowErrorCount, final Instant now) {
        return jdbc.update("""
                UPDATE import_jobs SET status = 'failed', error = ?, error_detail = ?, rows = ?, row_errors = ?::jsonb,
                                       row_error_count = ?, finished_at = ?
                WHERE id = ? AND status IN ('queued', 'running')""", error, detail, rows, json(rowErrors),
                rowErrorCount, Timestamp.from(now), id) == 1;
    }

    /** Cancels an import awaiting its upload or queued; {@code false} if it is neither. */
    boolean cancel(final UUID id, final Instant now) {
        return jdbc.update("""
                UPDATE import_jobs SET status = 'cancelled', finished_at = ?
                WHERE id = ? AND status IN ('awaiting_upload', 'queued')""", Timestamp.from(now), id) == 1;
    }

    /** Imports whose upload link expired before they were started. */
    List<ImportJob> abandoned(final Instant expiredBefore, final int limit) {
        return jdbc.query("SELECT " + COLUMNS + """
                 FROM import_jobs WHERE status = 'awaiting_upload' AND upload_expires_at < ?
                ORDER BY upload_expires_at LIMIT ?""", ROW, Timestamp.from(expiredBefore), limit);
    }

    /** The date ranges earlier imports added to a site's environment. */
    List<DateRange> imported(final UUID siteId, final String environment, final UUID except) {
        return jdbc.query("""
                SELECT first_date, last_date FROM import_jobs
                WHERE site_id = ? AND environment = ? AND status = 'succeeded' AND id <> ?
                ORDER BY first_date""", (row, number) -> new DateRange(row.getObject(1, LocalDate.class),
                row.getObject(2, LocalDate.class)), siteId, environment, except);
    }

    /** A site's hostnames, so that its own pages are not referrals. */
    Set<String> hostnames(final UUID siteId) {
        return Set.copyOf(jdbc.queryForList("SELECT hostname FROM site_hostnames WHERE site_id = ?", String.class,
                siteId));
    }

    /** An active site's timezone and retention period, for the import job. */
    Optional<Site> site(final UUID siteId) {
        return jdbc.query("SELECT timezone, retention_months FROM sites WHERE id = ? AND status = 'active'",
                (row, number) -> new Site(row.getString(1), row.getInt(2)), siteId).stream().findFirst();
    }

    /**
     * What the import job needs of a site.
     *
     * @param timezone its timezone
     * @param retentionMonths how many months of data it keeps
     */
    record Site(String timezone, int retentionMonths) {
    }

    /**
     * Local dates, both included.
     *
     * @param from the first
     * @param to the last
     */
    record DateRange(LocalDate from, LocalDate to) {

        /** Whether a date lies within the range. */
        boolean contains(final LocalDate date) {
            return !date.isBefore(from) && !date.isAfter(to);
        }
    }

    private static String json(final List<ImportJob.RowError> rowErrors) {
        final ArrayNode array = JsonNodeFactory.instance.arrayNode();
        for (final ImportJob.RowError error : rowErrors) {
            final ObjectNode node = array.addObject();
            node.put("row", error.row());
            if (error.field() == null) {
                node.putNull("field");
            } else {
                node.put("field", error.field());
            }
            node.put("message", error.message());
        }
        return JSON.writeValueAsString(array);
    }

    private static ImportJob map(final ResultSet row, final int number) throws SQLException {
        final List<ImportJob.RowError> rowErrors = new ArrayList<>();
        for (final JsonNode error : JSON.readTree(row.getString("row_errors"))) {
            final JsonNode field = error.get("field");
            rowErrors.add(new ImportJob.RowError(error.get("row").asLong(),
                    field == null || field.isNull() ? null : field.asString(), error.get("message").asString()));
        }
        return new ImportJob(row.getObject("id", UUID.class), row.getObject("organization_id", UUID.class),
                row.getObject("site_id", UUID.class), row.getObject("requested_by", UUID.class),
                row.getString("source"), row.getString("environment"), row.getString("file_name"),
                row.getLong("size_bytes"), row.getString("status"), row.getString("error"),
                row.getString("error_detail"), nullableLong(row, "rows"), nullableLong(row, "imported_rows"),
                rowErrors, row.getLong("row_error_count"), row.getObject("first_date", LocalDate.class),
                row.getObject("last_date", LocalDate.class), Objects.requireNonNull(instant(row, "created_at")),
                Objects.requireNonNull(instant(row, "upload_expires_at")), instant(row, "finished_at"));
    }

    private static @Nullable Long nullableLong(final ResultSet row, final String column) throws SQLException {
        final long value = row.getLong(column);
        return row.wasNull() ? null : value;
    }

    private static @Nullable Instant instant(final ResultSet row, final String column) throws SQLException {
        final Timestamp timestamp = row.getTimestamp(column);
        return timestamp == null ? null : timestamp.toInstant();
    }
}
