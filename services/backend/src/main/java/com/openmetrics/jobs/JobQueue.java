package com.openmetrics.jobs;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Enqueues jobs and reads their state (ADR 021). Jobs live in the PostgreSQL table {@code jobs}; a worker instance
 * runs them with the {@link JobHandler} of their type. Enqueueing inside a transaction makes the job part of it: it
 * exists only if the transaction commits.
 */
@Component
public class JobQueue {

    private static final String COLUMNS =
            "id, type, status, attempts, max_attempts, run_at, last_error, created_at, started_at, finished_at";

    private final JdbcTemplate jdbc;

    private final JsonMapper json;

    private final JobsProperties properties;

    JobQueue(final JdbcTemplate jdbc, final JsonMapper json, final JobsProperties properties) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
        this.json = Objects.requireNonNull(json, "json must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
    }

    /**
     * Enqueues a job. If the request has a key that a job already has, nothing is enqueued and that job's id is
     * returned; a key is free again once its job is deleted after the retention period.
     *
     * @param request the job
     * @return the id of the enqueued job, or of the job that has the key
     */
    public UUID enqueue(final JobRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        final String payload = request.payload() == null ? "{}" : json.writeValueAsString(request.payload());
        final int maxAttempts = request.maxAttempts() == null ? properties.maxAttempts() : request.maxAttempts();
        final Instant runAt = request.runAt();
        final List<UUID> inserted = jdbc.queryForList("""
                INSERT INTO jobs (id, type, payload, key, max_attempts, run_at)
                VALUES (?, ?, ?::jsonb, ?, ?, coalesce(?, now()))
                ON CONFLICT (key) DO NOTHING
                RETURNING id""", UUID.class, UUID.randomUUID(), request.type(), payload, request.key(), maxAttempts,
                runAt == null ? null : Timestamp.from(runAt));
        if (!inserted.isEmpty()) {
            return inserted.getFirst();
        }
        return jdbc.queryForObject("SELECT id FROM jobs WHERE key = ?", UUID.class, request.key());
    }

    /**
     * Enqueues a job that runs now.
     *
     * @param type the job's type
     * @param payload its input, serialized to JSON, or {@code null}
     * @return the job's id
     */
    public UUID enqueue(final String type, final @Nullable Object payload) {
        return enqueue(JobRequest.of(type, payload));
    }

    /**
     * Returns the state of the job enqueued with a key.
     *
     * @param key the key given to {@link JobRequest#withKey}
     * @return its state, or empty if no job has this key (or it was deleted after the retention period)
     */
    public Optional<JobInfo> findByKey(final String key) {
        Objects.requireNonNull(key, "key must not be null");
        return jdbc.query("SELECT " + COLUMNS + " FROM jobs WHERE key = ?", JobQueue::info, key).stream().findFirst();
    }

    /**
     * Returns the state of a job.
     *
     * @param id the job's id
     * @return its state, or empty if there is no such job (or it was deleted after the retention period)
     */
    public Optional<JobInfo> find(final UUID id) {
        Objects.requireNonNull(id, "id must not be null");
        return jdbc.query("SELECT " + COLUMNS + " FROM jobs WHERE id = ?", JobQueue::info, id).stream().findFirst();
    }

    /**
     * Cancels a job that has not started yet, or that waits for a retry.
     *
     * @param id the job's id
     * @return {@code true} if it was queued and is now cancelled; {@code false} if it runs, is finished or does not
     *     exist
     */
    public boolean cancel(final UUID id) {
        Objects.requireNonNull(id, "id must not be null");
        return jdbc.update("""
                UPDATE jobs SET status = 'cancelled', finished_at = now()
                WHERE id = ? AND status = 'queued'""", id) == 1;
    }

    private static JobInfo info(final ResultSet row, final int rowNumber) throws SQLException {
        return new JobInfo(
                row.getObject("id", UUID.class),
                row.getString("type"),
                JobStatus.of(row.getString("status")),
                row.getInt("attempts"),
                row.getInt("max_attempts"),
                row.getTimestamp("run_at").toInstant(),
                row.getString("last_error"),
                row.getTimestamp("created_at").toInstant(),
                instant(row.getTimestamp("started_at")),
                instant(row.getTimestamp("finished_at")));
    }

    private static @Nullable Instant instant(final @Nullable Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }
}
