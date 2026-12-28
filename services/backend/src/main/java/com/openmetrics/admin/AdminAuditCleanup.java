package com.openmetrics.admin;

import com.openmetrics.Jobs;
import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import java.time.Clock;
import java.time.Duration;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Deletes the {@code admin_audit} rows of calls more than {@code openmetrics.admin.audit-retention} ago, every
 * {@code openmetrics.admin.audit-cleanup-interval}, on one instance at a time.
 */
@Component
@OnlyInRoles(Role.WORKER)
class AdminAuditCleanup {

    private static final String TASK = "admin-audit-cleanup";

    private static final Logger LOG = LoggerFactory.getLogger(AdminAuditCleanup.class);

    private final AdminAudit audit;

    private final AdminProperties properties;

    private final Jobs jobs;

    private final Clock clock;

    AdminAuditCleanup(final AdminAudit audit, final AdminProperties properties, final Jobs jobs, final Clock clock) {
        this.audit = Objects.requireNonNull(audit, "audit must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.jobs = Objects.requireNonNull(jobs, "jobs must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Scheduled(fixedDelayString = "${openmetrics.admin.audit-cleanup-interval:6h}",
            initialDelayString = "${openmetrics.admin.audit-cleanup-interval:6h}")
    void run() {
        jobs.run(TASK, Duration.ofMinutes(5), () -> LOG.info("Deleted {} old admin audit rows", deleteOld()));
    }

    /**
     * Deletes the rows older than the retention.
     *
     * @return how many were deleted
     */
    int deleteOld() {
        return audit.deleteBefore(clock.instant().minus(properties.auditRetention()));
    }
}
