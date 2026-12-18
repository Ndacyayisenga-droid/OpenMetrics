package com.openmetrics.privacy;

import com.openmetrics.Jobs;
import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.audit.Actor;
import com.openmetrics.usage.UsageMetering;
import java.time.Duration;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The first step of the deletion lifecycle (docs/ARCHITECTURE.md section 9.2): moves {@code requested} deletions to
 * {@code scheduled}, after closing the deleted site's open usage days ({@link UsageMetering#closeOpenDays}), so its
 * events are in the usage ledger before the deletion job removes them (ADR 016). Runs in the worker role every
 * {@code openmetrics.privacy.deletion-scheduling-interval} as the job {@value #JOB} ({@link Jobs}: one instance at a
 * time). A request that cannot be scheduled stays {@code requested} and is tried again at the next run.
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

    DeletionScheduling(final DeletionRequests requests, final UsageMetering usage,
            final PlatformTransactionManager transactionManager, final Jobs jobs) {
        this.requests = Objects.requireNonNull(requests, "requests must not be null");
        this.usage = Objects.requireNonNull(usage, "usage must not be null");
        this.transactions = new TransactionTemplate(
                Objects.requireNonNull(transactionManager, "transactionManager must not be null"));
        this.jobs = Objects.requireNonNull(jobs, "jobs must not be null");
    }

    @Scheduled(fixedDelayString = "${openmetrics.privacy.deletion-scheduling-interval:5m}",
            initialDelayString = "${openmetrics.privacy.deletion-scheduling-interval:5m}")
    void run() {
        jobs.run(JOB, Duration.ofMinutes(30), () -> LOG.info("Scheduled {} deletion requests", scheduleRequested()));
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
                }
                if (Boolean.TRUE.equals(transactions.execute(status -> requests.move(request.id(),
                        DeletionStatus.REQUESTED, DeletionStatus.SCHEDULED, Actor.system())))) {
                    scheduled++;
                }
            } catch (final RuntimeException exception) {
                LOG.error("Deletion request {} not scheduled; tried again at the next run", request.id(), exception);
            }
        }
        return scheduled;
    }
}
