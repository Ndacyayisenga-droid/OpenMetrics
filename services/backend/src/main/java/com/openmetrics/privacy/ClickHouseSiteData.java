package com.openmetrics.privacy;

import com.openmetrics.ClickHouse;
import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.jobs.JobInfo;
import com.openmetrics.jobs.JobQueue;
import com.openmetrics.jobs.JobStatus;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import javax.sql.DataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * A site's rows in ClickHouse: the raw events, the rollups and their staging tables. One
 * {@code DELETE} mutation per table covers every site of a run, because a mutation rewrites the table's data parts
 * (section 9.2: batched once a day). Mutations run in the background; the store is {@link #busy()} until ClickHouse has finished them
 * ({@code system.mutations}), and only then are the remaining rows counted.
 *
 * <p>A data deletion (scope {@code data}) was hidden when it was accepted ({@link DataDeletionHiding}): its rows of
 * {@code events} and {@code ingest_diagnostics} are masked by lightweight deletes and its rollup days rebuilt. The
 * daily run removes the masked rows for good with the same kind of mutation, one per table for every data deletion
 * of the run. It is verified when no matching row is left on disk ({@code apply_deleted_mask = 0}) and the rollups
 * were rebuilt from the events without them.
 */
@Component
@OnlyInRoles(Role.WORKER)
class ClickHouseSiteData implements SiteDataStore {

    /** Every ClickHouse table with site data. A new table is added here in the migration's change (ADR 015). */
    static final List<String> TABLES = List.of("events", "events_daily", "events_daily_staging", "sessions",
            "sessions_staging", "pages_daily", "pages_daily_staging", "breakdowns_daily",
            "breakdowns_daily_staging", "ingest_diagnostics", "import_staging");

    private final JdbcTemplate clickHouse;

    private final DeletionRequests requests;

    private final JobQueue jobQueue;

    ClickHouseSiteData(@ClickHouse final DataSource clickHouse, final DeletionRequests requests,
            final JobQueue jobQueue) {
        this.clickHouse = new JdbcTemplate(Objects.requireNonNull(clickHouse, "clickHouse must not be null"));
        this.requests = Objects.requireNonNull(requests, "requests must not be null");
        this.jobQueue = Objects.requireNonNull(jobQueue, "jobQueue must not be null");
    }

    @Override
    public String name() {
        return "clickhouse";
    }

    @Override
    public void delete(final List<DeletionRequest> deletions) {
        final List<DeletionRequest> sites = deletions.stream().filter(request -> !request.isData()).toList();
        final List<DeletionRequest> data = deletions.stream().filter(DeletionRequest::isData).toList();
        if (!sites.isEmpty()) {
            // Literals, not parameters: ALTER statements take no bound values. UUID.toString() is only hex digits
            // and dashes, so nothing from outside reaches the statement.
            final String siteIds = sites.stream()
                    .map(request -> ClickHouseLiterals.uuid(
                            Objects.requireNonNull(request.siteId(), "a site deletion request has a site")))
                    .collect(Collectors.joining(", "));
            for (final String table : TABLES) {
                clickHouse.execute("ALTER TABLE " + table + " DELETE WHERE site_id IN (" + siteIds + ")");
            }
        }
        if (!data.isEmpty()) {
            // Built by DataCriteria from escaped values (ClickHouseLiterals). A mutation's condition does not see
            // the rows a lightweight delete hid, so the condition removes what was not hidden (a hiding job that
            // never ran), and APPLY DELETED MASK rewrites the parts that hold hidden rows without them.
            clickHouse.execute("ALTER TABLE events DELETE WHERE " + data.stream()
                    .map(request -> "(" + eventsCondition(request) + ")").collect(Collectors.joining(" OR ")));
            clickHouse.execute("ALTER TABLE events APPLY DELETED MASK");
            clickHouse.execute("ALTER TABLE ingest_diagnostics DELETE WHERE " + data.stream()
                    .map(request -> "(" + diagnosticsCondition(request) + ")").collect(Collectors.joining(" OR ")));
            clickHouse.execute("ALTER TABLE ingest_diagnostics APPLY DELETED MASK");
        }
    }

    /** Unfinished mutations on the site tables; a failing one counts too, the verification then finds its rows. */
    @Override
    public boolean busy() {
        return Boolean.TRUE.equals(clickHouse.queryForObject("""
                SELECT count() > 0 FROM system.mutations
                WHERE database = currentDatabase() AND table IN (%s)
                  AND NOT is_done AND latest_fail_reason = ''
                """.formatted(TABLES.stream().map(table -> "'" + table + "'").collect(Collectors.joining(", "))),
                Boolean.class));
    }

    @Override
    public boolean holdsData(final DeletionRequest request) {
        if (request.isData()) {
            return holdsMatchingRows(request) || !rollupsRebuilt(request);
        }
        final String site = Objects.requireNonNull(request.siteId(), "a site deletion request has a site").toString();
        return TABLES.stream().anyMatch(table -> Boolean.TRUE.equals(clickHouse.queryForObject(
                "SELECT count() > 0 FROM " + table + " WHERE site_id = toUUID(?)", Boolean.class, site)));
    }

    /** Whether a matching row is still on disk, hidden or not. */
    private boolean holdsMatchingRows(final DeletionRequest request) {
        return count("events", eventsCondition(request)) || count("ingest_diagnostics", diagnosticsCondition(request));
    }

    private boolean count(final String table, final String condition) {
        return Boolean.TRUE.equals(clickHouse.queryForObject("SELECT count() > 0 FROM " + table + " WHERE " + condition
                + " SETTINGS apply_deleted_mask = 0", Boolean.class));
    }

    /** Whether the events were hidden and every affected rollup day was built again without them. */
    private boolean rollupsRebuilt(final DeletionRequest request) {
        final List<LocalDate> days = requests.hiddenDays(request.id()).orElse(null);
        if (days == null || !requests.hidden(request.id())) {
            return false;
        }
        return days.isEmpty() || jobQueue.findByKey(DataDeletionHiding.REBUILD_JOB + ":" + request.id())
                .map(JobInfo::status).filter(status -> status == JobStatus.SUCCEEDED).isPresent();
    }

    private static String eventsCondition(final DeletionRequest request) {
        return Objects.requireNonNull(request.criteria(), "a data deletion has criteria")
                .eventsCondition(Objects.requireNonNull(request.siteId(), "a data deletion has a site"),
                        request.dataCutoff());
    }

    private static String diagnosticsCondition(final DeletionRequest request) {
        return Objects.requireNonNull(request.criteria(), "a data deletion has criteria")
                .diagnosticsCondition(Objects.requireNonNull(request.siteId(), "a data deletion has a site"),
                        request.dataCutoff());
    }
}
