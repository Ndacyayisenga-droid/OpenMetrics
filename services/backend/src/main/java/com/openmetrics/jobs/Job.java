package com.openmetrics.jobs;

import java.util.Objects;
import java.util.UUID;
import tools.jackson.databind.JsonNode;

/**
 * One attempt at a job, as its {@link JobHandler} gets it.
 *
 * @param id the job's id
 * @param type the job's type
 * @param payload the job's input, as it was enqueued
 * @param attempt which attempt this is, from 1
 * @param maxAttempts how many attempts the job has; the last attempt's failure fails the job
 */
public record Job(UUID id, String type, JsonNode payload, int attempt, int maxAttempts) {

    /**
     * Creates an attempt.
     *
     * @param id not null
     * @param type not null
     * @param payload not null
     * @param attempt at least 1
     * @param maxAttempts at least 1
     */
    public Job {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(type, "type must not be null");
        Objects.requireNonNull(payload, "payload must not be null");
        if (attempt < 1 || maxAttempts < 1) {
            throw new IllegalArgumentException("attempt and maxAttempts must be at least 1");
        }
    }

    /**
     * Returns whether a failure of this attempt fails the job.
     *
     * @return {@code true} if no attempt follows this one
     */
    public boolean lastAttempt() {
        return attempt >= maxAttempts;
    }
}
