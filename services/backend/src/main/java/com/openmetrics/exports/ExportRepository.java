package com.openmetrics.exports;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

/** The {@code export_jobs} table. Status changes only move forward, from the state they expect. */
@Repository
class ExportRepository {

    private static final String COLUMNS = """
            id, organization_id, site_id, requested_by, dataset, format, environment, from_date, to_date, status, error,
            rows, size_bytes, requested_at, finished_at, expires_at, schedule_id""";

    private static final RowMapper<ExportJob> ROW = ExportRepository::map;

    private final JdbcTemplate jdbc;

    ExportRepository(final JdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
    }

    /** Creates a queued export. */
    ExportJob insert(final UUID organizationId, final UUID siteId, final @Nullable UUID requestedBy,
            final String dataset, final String format, final @Nullable String environment, final LocalDate from,
            final LocalDate to, final @Nullable UUID scheduleId) {
        return Objects.requireNonNull(jdbc.queryForObject("""
                INSERT INTO export_jobs (organization_id, site_id, requested_by, dataset, format, environment, from_date,
                                         to_date, schedule_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                RETURNING""" + " " + COLUMNS, ROW, organizationId, siteId, requestedBy, dataset, format, environment,
                from, to, scheduleId));
    }

    Optional<ExportJob> find(final UUID id) {
        return jdbc.query("SELECT " + COLUMNS + " FROM export_jobs WHERE id = ?", ROW, id).stream().findFirst();
    }

    /** A site's exports, newest first: the open ones, and those that ended after {@code endedAfter}. */
    List<ExportJob> page(final UUID siteId, final @Nullable UUID afterId, final Instant endedAfter, final int limit) {
        return jdbc.query("SELECT " + COLUMNS + " " + """
                FROM export_jobs
                WHERE site_id = ? AND (finished_at IS NULL OR finished_at > ?) AND (?::uuid IS NULL OR id < ?)
                ORDER BY id DESC
                LIMIT ?""", ROW, siteId, Timestamp.from(endedAfter), afterId, afterId, limit);
    }

    /**
     * Counts the organization's open exports, locking the organization's row until the transaction ends, so two
     * requests at once cannot both pass the limit.
     */
    int lockAndCountOpen(final UUID organizationId) {
        jdbc.queryForList("SELECT id FROM organizations WHERE id = ? FOR UPDATE", UUID.class, organizationId);
        return Objects.requireNonNull(jdbc.queryForObject(
                "SELECT count(*) FROM export_jobs WHERE organization_id = ? AND status IN ('queued', 'running')",
                Integer.class, organizationId));
    }

    /** Moves a queued export to running; {@code false} if it is no longer queued or running. */
    boolean start(final UUID id) {
        return jdbc.update("UPDATE export_jobs SET status = 'running' WHERE id = ? AND status IN ('queued', 'running')",
                id) == 1;
    }

    /** Records the file of a running export; {@code false} if it was cancelled meanwhile. */
    boolean succeed(final UUID id, final long rows, final long sizeBytes, final Instant now, final Instant expiresAt) {
        return jdbc.update("""
                UPDATE export_jobs SET status = 'succeeded', rows = ?, size_bytes = ?, finished_at = ?, expires_at = ?
                WHERE id = ? AND status = 'running'""", rows, sizeBytes, Timestamp.from(now), Timestamp.from(expiresAt),
                id) == 1;
    }

    /** Fails an open export; {@code false} if it is no longer open. */
    boolean fail(final UUID id, final String error, final Instant now) {
        return jdbc.update("""
                UPDATE export_jobs SET status = 'failed', error = ?, finished_at = ?
                WHERE id = ? AND status IN ('queued', 'running')""", error, Timestamp.from(now), id) == 1;
    }

    /** Cancels an open export; {@code false} if it is no longer open. */
    boolean cancel(final UUID id, final Instant now) {
        return jdbc.update("""
                UPDATE export_jobs SET status = 'cancelled', finished_at = ?
                WHERE id = ? AND status IN ('queued', 'running')""", Timestamp.from(now), id) == 1;
    }

    /** Marks a succeeded export's file as deleted; {@code false} if it was not succeeded. */
    boolean expire(final UUID id, final Instant now) {
        return jdbc.update("""
                UPDATE export_jobs SET status = 'expired', expires_at = LEAST(expires_at, ?)
                WHERE id = ? AND status = 'succeeded'""", Timestamp.from(now), id) == 1;
    }

    /** Succeeded exports whose file is due for deletion. */
    List<ExportJob> expiring(final Instant now, final int limit) {
        return jdbc.query("SELECT " + COLUMNS
                + " FROM export_jobs WHERE status = 'succeeded' AND expires_at <= ? ORDER BY expires_at LIMIT ?",
                ROW, Timestamp.from(now), limit);
    }

    /** The site's name and the requester's email address, for the email when an export is ready. */
    Optional<Recipient> recipient(final ExportJob export) {
        if (export.requestedBy() == null) {
            return Optional.empty();
        }
        return jdbc.query("""
                SELECT u.email, s.name, u.locale FROM users u, sites s
                WHERE u.id = ? AND u.disabled_at IS NULL AND s.id = ?""",
                (row, number) -> new Recipient(row.getString(1), row.getString(2), row.getString(3)),
                export.requestedBy(),
                export.siteId()).stream().findFirst();
    }

    /**
     * Who gets the email when an export is ready.
     *
     * @param email the requester's address
     * @param siteName the site's name
     * @param locale the requester's language tag, or null
     */
    record Recipient(String email, String siteName, @Nullable String locale) {
    }

    private static ExportJob map(final ResultSet row, final int number) throws SQLException {
        final long rows = row.getLong("rows");
        final boolean noRows = row.wasNull();
        final long size = row.getLong("size_bytes");
        final boolean noSize = row.wasNull();
        return new ExportJob(row.getObject("id", UUID.class), row.getObject("organization_id", UUID.class),
                row.getObject("site_id", UUID.class), row.getObject("requested_by", UUID.class),
                row.getString("dataset"), row.getString("format"), row.getString("environment"),
                row.getObject("from_date", LocalDate.class), row.getObject("to_date", LocalDate.class),
                row.getString("status"), row.getString("error"), noRows ? null : rows, noSize ? null : size,
                instant(row, "requested_at"), instant(row, "finished_at"), instant(row, "expires_at"),
                row.getObject("schedule_id", UUID.class));
    }

    private static @Nullable Instant instant(final ResultSet row, final String column) throws SQLException {
        final Timestamp timestamp = row.getTimestamp(column);
        return timestamp == null ? null : timestamp.toInstant();
    }
}
