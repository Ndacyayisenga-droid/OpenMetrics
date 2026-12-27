package com.openmetrics.jobs;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * The state of a job, for status pages and tests.
 *
 * @param id the job's id
 * @param type its type
 * @param status where it is in its life
 * @param attempts how many attempts started
 * @param maxAttempts how many attempts it has
 * @param runAt when it is due (for a queued job)
 * @param lastError the class of the last attempt's exception, or {@code null}
 * @param createdAt when it was enqueued
 * @param startedAt when its last attempt started, or {@code null}
 * @param finishedAt when it finished, or {@code null}
 */
public record JobInfo(
        UUID id,
        String type,
        JobStatus status,
        int attempts,
        int maxAttempts,
        Instant runAt,
        @Nullable String lastError,
        Instant createdAt,
        @Nullable Instant startedAt,
        @Nullable Instant finishedAt) {

    /**
     * Creates the state.
     *
     * @param id not null
     * @param type not null
     * @param status not null
     * @param attempts not negative
     * @param maxAttempts at least 1
     * @param runAt not null
     * @param lastError or {@code null}
     * @param createdAt not null
     * @param startedAt or {@code null}
     * @param finishedAt or {@code null}
     */
    public JobInfo {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(type, "type must not be null");
        Objects.requireNonNull(status, "status must not be null");
        Objects.requireNonNull(runAt, "runAt must not be null");
        Objects.requireNonNull(createdAt, "createdAt must not be null");
    }
}
