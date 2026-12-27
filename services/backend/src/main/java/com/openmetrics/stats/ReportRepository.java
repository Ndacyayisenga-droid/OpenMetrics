package com.openmetrics.stats;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Custom report definitions in PostgreSQL ({@code report_definitions}). Every read and write names the site, which
 * the caller has authorized, so a report of another site is never found.
 */
@Repository
@OnlyInRoles({Role.APP, Role.WORKER})
class ReportRepository {

    private static final String COLUMNS = "id, name, type, dimension, time_interval, metrics, filters, range_preset,"
            + " range_from, range_to, environment, row_limit, chart, created_by, created_at, updated_at";

    private final JdbcTemplate jdbc;

    ReportRepository(final JdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
    }

    /**
     * Returns the site's reports, sorted by name regardless of case.
     *
     * @param siteId the site
     * @return the reports
     */
    List<StoredReport> list(final UUID siteId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM report_definitions WHERE site_id = ? ORDER BY lower(name), id",
                ReportRepository::report, siteId);
    }

    /**
     * Returns a report of the site.
     *
     * @param siteId the site
     * @param reportId the report
     * @return the report, or empty
     */
    Optional<StoredReport> find(final UUID siteId, final UUID reportId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM report_definitions WHERE site_id = ? AND id = ?",
                ReportRepository::report, siteId, reportId).stream().findFirst();
    }

    /**
     * Locks the site's reports for the rest of the transaction, so concurrent saves count them one after another.
     *
     * @param siteId the site
     */
    void lock(final UUID siteId) {
        jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", row -> { }, "report_definitions:" + siteId);
    }

    /**
     * Counts the site's reports.
     *
     * @param siteId the site
     * @return the number of reports
     */
    int count(final UUID siteId) {
        return Objects.requireNonNull(jdbc.queryForObject(
                "SELECT count(*) FROM report_definitions WHERE site_id = ?", Integer.class, siteId));
    }

    /**
     * Saves a report.
     *
     * @param siteId the site
     * @param name the name, trimmed
     * @param spec the checked definition
     * @param createdBy the user who saved it
     * @return the saved report
     * @throws org.springframework.dao.DuplicateKeyException if the site has a report with this name in any case
     */
    StoredReport create(final UUID siteId, final String name, final ReportSpec spec, final UUID createdBy) {
        return Objects.requireNonNull(jdbc.queryForObject("""
                INSERT INTO report_definitions (site_id, name, type, dimension, time_interval, metrics, filters,
                    range_preset, range_from, range_to, environment, row_limit, chart, created_by)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                RETURNING\s""" + COLUMNS, ReportRepository::report,
                concat(concat(new Object[] {siteId}, columns(name, spec)), createdBy)));
    }

    /**
     * Replaces a report's name and definition.
     *
     * @param siteId the site
     * @param reportId the report
     * @param name the name, trimmed
     * @param spec the checked definition
     * @return the changed report, or empty if it does not exist
     * @throws org.springframework.dao.DuplicateKeyException if another report of the site has this name in any case
     */
    Optional<StoredReport> update(final UUID siteId, final UUID reportId, final String name, final ReportSpec spec) {
        return jdbc.query("""
                UPDATE report_definitions SET name = ?, type = ?, dimension = ?, time_interval = ?, metrics = ?,
                    filters = ?, range_preset = ?, range_from = ?, range_to = ?, environment = ?, row_limit = ?,
                    chart = ?
                WHERE site_id = ? AND id = ?
                RETURNING\s""" + COLUMNS, ReportRepository::report, concat(columns(name, spec), siteId, reportId))
                .stream().findFirst();
    }

    /**
     * Deletes a report of the site.
     *
     * @param siteId the site
     * @param reportId the report
     * @return whether it existed
     */
    boolean delete(final UUID siteId, final UUID reportId) {
        return jdbc.update("DELETE FROM report_definitions WHERE site_id = ? AND id = ?", siteId, reportId) > 0;
    }

    /** The name and the definition's columns, in table order. */
    private static Object[] columns(final String name, final ReportSpec spec) {
        return new Object[] {name, spec.type().apiName(),
            spec.dimension() == null ? null : spec.dimension().apiName(),
            spec.interval() == null ? null : spec.interval().name().toLowerCase(Locale.ROOT),
            spec.metrics().stream().map(Metric::apiName).toArray(String[]::new),
            spec.filters().toArray(String[]::new), spec.preset().apiName(),
            spec.from() == null ? null : Date.valueOf(spec.from()),
            spec.to() == null ? null : Date.valueOf(spec.to()), spec.environment(), spec.limit(),
            spec.chart().apiName()};
    }

    private static Object[] concat(final Object[] values, final Object... more) {
        final Object[] all = Arrays.copyOf(values, values.length + more.length);
        System.arraycopy(more, 0, all, values.length, more.length);
        return all;
    }

    private static StoredReport report(final ResultSet row, final int rowNumber) throws SQLException {
        final String dimension = row.getString("dimension");
        final String interval = row.getString("time_interval");
        final int limit = row.getInt("row_limit");
        final boolean hasLimit = !row.wasNull();
        final String preset = row.getString("range_preset");
        final ReportSpec spec = new ReportSpec(ReportSpec.Type.of(row.getString("type")),
                dimension == null ? null : Dimension.valueOf(dimension.toUpperCase(Locale.ROOT)),
                interval == null ? null : Interval.valueOf(interval.toUpperCase(Locale.ROOT)),
                Arrays.stream((String[]) row.getArray("metrics").getArray())
                        .map(name -> Metric.valueOf(name.toUpperCase(Locale.ROOT))).toList(),
                Arrays.asList((String[]) row.getArray("filters").getArray()),
                Arrays.stream(StatsRange.Preset.values()).filter(value -> value.apiName().equals(preset)).findFirst()
                        .orElseThrow(),
                date(row.getDate("range_from")), date(row.getDate("range_to")), row.getString("environment"),
                hasLimit ? limit : null, ReportSpec.Chart.of(row.getString("chart")));
        return new StoredReport(row.getObject("id", UUID.class), row.getString("name"), spec,
                row.getObject("created_by", UUID.class), row.getTimestamp("created_at").toInstant(),
                row.getTimestamp("updated_at").toInstant());
    }

    private static @Nullable LocalDate date(final @Nullable Date date) {
        return date == null ? null : date.toLocalDate();
    }

    /**
     * A saved report.
     *
     * @param id the report
     * @param name the name
     * @param spec the definition
     * @param createdBy the user who saved it, or {@code null} if their account was deleted
     * @param createdAt when it was saved
     * @param updatedAt when it was last changed
     */
    record StoredReport(UUID id, String name, ReportSpec spec, @Nullable UUID createdBy, Instant createdAt,
            Instant updatedAt) {

        /** Checks the values. */
        StoredReport {
            Objects.requireNonNull(id, "id must not be null");
            Objects.requireNonNull(name, "name must not be null");
            Objects.requireNonNull(spec, "spec must not be null");
            Objects.requireNonNull(createdAt, "createdAt must not be null");
            Objects.requireNonNull(updatedAt, "updatedAt must not be null");
        }
    }
}
