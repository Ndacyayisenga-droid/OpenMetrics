package com.openmetrics.exports;

import com.openmetrics.Jobs;
import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.storage.ObjectStorage;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Deletes the files of exports whose retention ended and marks them {@code expired}. The bucket's lifecycle rule
 * (docs/production.md, "Object storage") deletes anything this misses a day later.
 */
@Component
@OnlyInRoles(Role.WORKER)
class ExportCleanup {

    private static final Logger LOG = LoggerFactory.getLogger(ExportCleanup.class);

    private static final String TASK = "export-cleanup";

    private static final int BATCH = 500;

    private final ExportRepository exports;

    private final ObjectStorage storage;

    private final Jobs jobs;

    private final Clock clock;

    ExportCleanup(final ExportRepository exports, final ObjectStorage storage, final Jobs jobs, final Clock clock) {
        this.exports = Objects.requireNonNull(exports, "exports must not be null");
        this.storage = Objects.requireNonNull(storage, "storage must not be null");
        this.jobs = Objects.requireNonNull(jobs, "jobs must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Scheduled(fixedDelayString = "${openmetrics.exports.cleanup-interval:1h}",
            initialDelayString = "${openmetrics.exports.cleanup-interval:1h}")
    void run() {
        if (storage.enabled()) {
            jobs.run(TASK, Duration.ofMinutes(10), () -> LOG.info("Deleted the files of {} expired exports",
                    deleteExpired()));
        }
    }

    /**
     * Deletes the files of exports whose retention ended.
     *
     * @return how many were deleted
     */
    int deleteExpired() {
        int deleted = 0;
        List<ExportJob> due;
        do {
            final Instant now = clock.instant();
            due = exports.expiring(now, BATCH);
            for (final ExportJob export : due) {
                storage.delete(export.objectKey());
                exports.expire(export.id(), now);
                deleted++;
            }
        } while (due.size() == BATCH);
        return deleted;
    }
}
