package com.openmetrics.exports;

import com.openmetrics.audit.Actor;
import com.openmetrics.audit.AuditLog;
import com.openmetrics.audit.Target;
import com.openmetrics.jobs.JobQueue;
import com.openmetrics.jobs.JobRequest;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creates an export with its {@code export} job and audit record, in the caller's transaction: for the API
 * ({@link Exports}) and for schedules ({@link ExportScheduling}).
 */
@Component
class ExportQueue {

    private final ExportRepository exports;

    private final JobQueue jobs;

    private final AuditLog audit;

    ExportQueue(final ExportRepository exports, final JobQueue jobs, final AuditLog audit) {
        this.exports = Objects.requireNonNull(exports, "exports must not be null");
        this.jobs = Objects.requireNonNull(jobs, "jobs must not be null");
        this.audit = Objects.requireNonNull(audit, "audit must not be null");
    }

    /** Creates a queued export; the caller has checked the limits. */
    @Transactional(propagation = Propagation.MANDATORY)
    ExportJob queue(final Actor actor, final UUID organizationId, final UUID siteId, final @Nullable UUID requestedBy,
            final String dataset, final String format, final @Nullable String environment, final LocalDate from,
            final LocalDate to, final @Nullable UUID scheduleId) {
        final ExportJob export = exports.insert(organizationId, siteId, requestedBy, dataset, format, environment, from,
                to, scheduleId);
        jobs.enqueue(JobRequest.of(Exports.JOB_TYPE, Map.of("export_id", export.id().toString()))
                .withKey(Exports.JOB_TYPE + ":" + export.id()));
        final Map<String, String> details = new HashMap<>(Map.of("export_id", export.id().toString(), "dataset",
                dataset, "format", format));
        if (scheduleId != null) {
            details.put("schedule_id", scheduleId.toString());
        }
        audit.record(actor, "export.requested", new Target(organizationId, "site", siteId), details);
        return export;
    }
}
