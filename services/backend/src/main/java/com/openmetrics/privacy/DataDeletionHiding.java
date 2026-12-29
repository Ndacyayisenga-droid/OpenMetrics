package com.openmetrics.privacy;

import com.openmetrics.ClickHouse;
import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.jobs.Job;
import com.openmetrics.jobs.JobHandler;
import com.openmetrics.jobs.JobQueue;
import com.openmetrics.jobs.JobRequest;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Hides a data deletion's events from every query as soon as the request is accepted (docs/ARCHITECTURE.md section
 * 9.2): the job {@value DeletionRequests#HIDING_JOB}, enqueued with the request. It deletes the matching rows of
 * {@code events} and {@code ingest_diagnostics} with lightweight {@code DELETE}s, which hide them at once and leave
 * them on disk until the daily deletion run removes them ({@link ClickHouseSiteData}). Then it enqueues the job
 * {@value #REBUILD_JOB}, which computes the daily rollups and sessions of the affected local dates again without
 * them; days outside the rollups are read from the raw events, so they are hidden already.
 *
 * <p>The lightweight deletes of all hiding jobs run one at a time, on every instance: each holds the PostgreSQL
 * advisory lock {@value #DELETE_LOCK} while it deletes. Concurrent lightweight deletes on the same table lost rows twice
 * in CI (issues.md entry 91), and a deletion must never report data hidden that is still visible.
 *
 * <p>The affected dates are found before anything is hidden and stored with the request, so a retried job rebuilds
 * the same days even though the events are gone. Every step can run again.
 */
@Component
@OnlyInRoles(Role.WORKER)
class DataDeletionHiding implements JobHandler {

    /**
     * The job that rebuilds rollup days, handled in the Stats module (payload {@code {"days": ["yyyy-mm-dd", ...]}}).
     * Named here as a string because Stats depends on this module.
     */
    static final String REBUILD_JOB = "rollup-rebuild";

    /** Attempts of a rebuild: it waits while a rollup job runs, which can take a while. */
    static final int REBUILD_ATTEMPTS = 20;

    /** The advisory lock that serializes the lightweight deletes. */
    static final String DELETE_LOCK = "clickhouse-lightweight-delete";

    private static final Logger LOG = LoggerFactory.getLogger(DataDeletionHiding.class);

    private final DeletionRequests requests;

    private final JobQueue jobQueue;

    private final JdbcTemplate clickHouse;

    private final JdbcTemplate jdbc;

    private final TransactionTemplate transactions;

    DataDeletionHiding(final DeletionRequests requests, final JobQueue jobQueue,
            @ClickHouse final DataSource clickHouse, final JdbcTemplate jdbc,
            final PlatformTransactionManager transactionManager) {
        this.requests = Objects.requireNonNull(requests, "requests must not be null");
        this.jobQueue = Objects.requireNonNull(jobQueue, "jobQueue must not be null");
        this.clickHouse = new JdbcTemplate(Objects.requireNonNull(clickHouse, "clickHouse must not be null"));
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
        this.transactions = new TransactionTemplate(
                Objects.requireNonNull(transactionManager, "transactionManager must not be null"));
    }

    @Override
    public String type() {
        return DeletionRequests.HIDING_JOB;
    }

    @Override
    public void handle(final Job job) {
        final UUID id = UUID.fromString(job.payload().path("request_id").asString());
        final DeletionRequest request = requests.find(id).orElse(null);
        if (request == null || request.criteria() == null || request.siteId() == null
                || request.status() == DeletionStatus.CANCELLED) {
            LOG.warn("Data deletion {} not hidden: it does not exist, is not a data deletion or was cancelled", id);
            return;
        }
        final int days = hide(request);
        LOG.info("Data deletion {} hidden; {} rollup days to rebuild", id, days);
    }

    /**
     * Hides the request's events and enqueues the rebuild of the affected rollup days.
     *
     * @param request a data deletion
     * @return the number of affected local dates
     */
    int hide(final DeletionRequest request) {
        final DataCriteria criteria = Objects.requireNonNull(request.criteria(), "a data deletion has criteria");
        final UUID siteId = Objects.requireNonNull(request.siteId(), "a data deletion has a site");
        final String events = criteria.eventsCondition(siteId, request.dataCutoff());
        final List<LocalDate> days = requests.hiddenDays(request.id()).orElseGet(() -> {
            final List<LocalDate> found = clickHouse.queryForList(
                    "SELECT DISTINCT local_date FROM events WHERE " + events + " ORDER BY local_date", LocalDate.class);
            requests.recordHiddenDays(request.id(), found);
            return found;
        });
        // Literals, not parameters: built by DataCriteria from escaped values (ClickHouseLiterals).
        final String diagnostics = criteria.diagnosticsCondition(siteId, request.dataCutoff());
        transactions.executeWithoutResult(status -> {
            jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", row -> { }, DELETE_LOCK);
            clickHouse.execute("DELETE FROM events WHERE " + events);
            clickHouse.execute("DELETE FROM ingest_diagnostics WHERE " + diagnostics);
        });
        if (!days.isEmpty()) {
            jobQueue.enqueue(JobRequest.of(REBUILD_JOB, Map.of("days", days.stream().map(LocalDate::toString).toList()))
                    .withKey(REBUILD_JOB + ":" + request.id())
                    .withMaxAttempts(REBUILD_ATTEMPTS));
        }
        requests.recordHidden(request.id());
        return days.size();
    }
}
