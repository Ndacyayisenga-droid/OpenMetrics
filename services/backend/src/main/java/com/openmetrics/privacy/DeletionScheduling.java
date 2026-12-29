package com.openmetrics.privacy;

import com.openmetrics.Jobs;
import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.audit.Actor;
import com.openmetrics.usage.UsageMetering;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The first step of the deletion lifecycle (docs/ARCHITECTURE.md section 9.2): moves {@code requested} deletions to
 * {@code scheduled}.
 *
 * <ul>
 *   <li>A site deletion after closing the site's open usage days ({@link UsageMetering#closeOpenDays}), so its events
 *   are in the usage ledger before the deletion job removes them (ADR 016).</li>
 *   <li>An organization deletion at once: its sites got their own requests when it was made, and it is deleted
 *   after them ({@link DeletionExecution}).</li>
 *   <li>An account deletion once its grace period ({@code openmetrics.privacy.account-deletion-grace-period}) has
 *   passed, during which support can cancel it. In the same transaction it requests the deletion of every site of
 *   the organizations the user is the only member of; the account itself is deleted after them
 *   ({@link DeletionExecution}).</li>
 * </ul>
 *
 * <p>Each run also clears the property values of data deletions completed more than
 * {@code openmetrics.privacy.deletion-criteria-retention} ago (they may be personal data).
 *
 * <p>Runs in the worker role every {@code openmetrics.privacy.deletion-scheduling-interval} as the job {@value #JOB}
 * ({@link Jobs}: one instance at a time). A request that cannot be scheduled stays {@code requested} and is tried again at the next run.
 */
@Component
@OnlyInRoles(Role.WORKER)
class DeletionScheduling {

    static final String JOB = "deletion-scheduling";

    /** The most requests one run schedules; the rest wait for the next run. */
    static final int BATCH = 100;

    private static final Logger LOG = LoggerFactory.getLogger(DeletionScheduling.class);

    private final DeletionRequests requests;

    private final UsageMetering usage;

    private final TransactionTemplate transactions;

    private final Jobs jobs;

    private final JdbcTemplate jdbc;

    private final Clock clock;

    private final Duration gracePeriod;

    private final Duration criteriaRetention;

    DeletionScheduling(final DeletionRequests requests, final UsageMetering usage,
            final PlatformTransactionManager transactionManager, final Jobs jobs, final JdbcTemplate jdbc,
            final Clock clock, final PrivacyProperties properties) {
        this.requests = Objects.requireNonNull(requests, "requests must not be null");
        this.usage = Objects.requireNonNull(usage, "usage must not be null");
        this.transactions = new TransactionTemplate(
                Objects.requireNonNull(transactionManager, "transactionManager must not be null"));
        this.jobs = Objects.requireNonNull(jobs, "jobs must not be null");
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.gracePeriod = Objects.requireNonNull(properties, "properties must not be null").accountDeletionGracePeriod();
        this.criteriaRetention = properties.deletionCriteriaRetention();
    }

    @Scheduled(fixedDelayString = "${openmetrics.privacy.deletion-scheduling-interval:5m}",
            initialDelayString = "${openmetrics.privacy.deletion-scheduling-interval:5m}")
    void run() {
        jobs.run(JOB, Duration.ofMinutes(30), () -> {
            LOG.info("Scheduled {} deletion requests", scheduleRequested());
            clearExpiredCriteria();
        });
    }

    /**
     * Clears the property values of data deletions completed longer ago than the criteria retention.
     *
     * @return the number of requests changed
     */
    int clearExpiredCriteria() {
        final int cleared = requests.clearPropertyValues(clock.instant().minus(criteriaRetention));
        if (cleared > 0) {
            LOG.info("Cleared the property values of {} completed data deletions", cleared);
        }
        return cleared;
    }

    /**
     * Schedules the oldest {@value #BATCH} requested deletions.
     *
     * @return the number of requests scheduled
     */
    int scheduleRequested() {
        int scheduled = 0;
        for (final DeletionRequest request : requests.inStatus(DeletionStatus.REQUESTED, BATCH)) {
            try {
                if (request.siteId() != null) {
                    usage.closeOpenDays(request.siteId());
                } else if (!request.isOrganization()
                        && request.requestedAt().plus(gracePeriod).isAfter(clock.instant())) {
                    continue;
                }
                if (Boolean.TRUE.equals(transactions.execute(status -> schedule(request)))) {
                    scheduled++;
                }
            } catch (final RuntimeException exception) {
                LOG.error("Deletion request {} not scheduled; tried again at the next run", request.id(), exception);
            }
        }
        return scheduled;
    }

    private boolean schedule(final DeletionRequest request) {
        if (!requests.move(request.id(), DeletionStatus.REQUESTED, DeletionStatus.SCHEDULED, Actor.system())) {
            return false;
        }
        if (request.siteId() == null && !request.isOrganization()) {
            final UUID user = request.requestedBy();
            final List<OwnSite> sites = jdbc.query("""
                    SELECT s.organization_id, s.id FROM sites s
                    JOIN memberships m ON m.organization_id = s.organization_id AND m.user_id = ?
                    WHERE s.status = 'active'
                      AND NOT EXISTS (SELECT 1 FROM memberships o
                                      WHERE o.organization_id = s.organization_id AND o.user_id <> m.user_id)
                    FOR UPDATE OF s
                    """, (row, rowNumber) -> new OwnSite(row.getObject("organization_id", UUID.class),
                            row.getObject("id", UUID.class)), user);
            sites.forEach(site -> requests.requestSiteDeletion(user, site.organizationId(), site.siteId()));
        }
        return true;
    }

    /** An active site of an organization the user is the only member of. */
    private record OwnSite(UUID organizationId, UUID siteId) {
    }
}
