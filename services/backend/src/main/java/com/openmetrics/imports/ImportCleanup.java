package com.openmetrics.imports;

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
 * Cancels imports whose file was never uploaded and started before the upload link expired, and deletes a file
 * uploaded too late, every {@code openmetrics.imports.cleanup-interval}, on one instance at a time.
 */
@Component
@OnlyInRoles(Role.WORKER)
class ImportCleanup {

    private static final String TASK = "import-cleanup";

    private static final int BATCH = 100;

    private static final Logger LOG = LoggerFactory.getLogger(ImportCleanup.class);

    private final ImportRepository imports;

    private final ObjectStorage storage;

    private final Jobs jobs;

    private final Clock clock;

    ImportCleanup(final ImportRepository imports, final ObjectStorage storage, final Jobs jobs, final Clock clock) {
        this.imports = Objects.requireNonNull(imports, "imports must not be null");
        this.storage = Objects.requireNonNull(storage, "storage must not be null");
        this.jobs = Objects.requireNonNull(jobs, "jobs must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Scheduled(fixedDelayString = "${openmetrics.imports.cleanup-interval:1h}",
            initialDelayString = "${openmetrics.imports.cleanup-interval:1h}")
    void run() {
        if (storage.enabled()) {
            jobs.run(TASK, Duration.ofMinutes(10), () -> LOG.info("Cancelled {} imports that were never started",
                    cancelAbandoned()));
        }
    }

    /**
     * Cancels the imports whose upload link expired, and deletes their files.
     *
     * @return how many were cancelled
     */
    int cancelAbandoned() {
        int cancelled = 0;
        List<ImportJob> due;
        do {
            final Instant now = clock.instant();
            due = imports.abandoned(now, BATCH);
            for (final ImportJob job : due) {
                storage.delete(job.objectKey());
                if (imports.cancel(job.id(), now)) {
                    cancelled++;
                }
            }
        } while (due.size() == BATCH);
        return cancelled;
    }
}
