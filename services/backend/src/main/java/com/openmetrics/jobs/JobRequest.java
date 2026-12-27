package com.openmetrics.jobs;

import java.time.Instant;
import java.util.Objects;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * A job to enqueue.
 *
 * @param type the type of the job, which picks its {@link JobHandler}
 * @param payload the job's input, serialized to JSON; {@code null} for none
 * @param key an optional key: enqueueing a key that is taken returns the job that has it, so the same work is
 *     enqueued at most once (for example {@code export-schedule:<id>:2026-12-27})
 * @param runAt when the job is due, at the earliest; {@code null} for now
 * @param maxAttempts how often it runs before it fails; {@code null} for the configured default
 */
public record JobRequest(
        String type,
        @Nullable Object payload,
        @Nullable String key,
        @Nullable Instant runAt,
        @Nullable Integer maxAttempts) {

    private static final Pattern TYPE = Pattern.compile("[a-z][a-z0-9-]{0,62}");

    /**
     * Creates a request.
     *
     * @param type a valid type (see {@link JobHandler#type()})
     * @param payload the input or {@code null}
     * @param key the key or {@code null}; 1 to 200 characters
     * @param runAt when the job is due or {@code null}
     * @param maxAttempts between 1 and 100, or {@code null}
     */
    public JobRequest {
        requireValidType(type);
        if (key != null && (key.isEmpty() || key.length() > 200)) {
            throw new IllegalArgumentException("key must have 1 to 200 characters");
        }
        if (maxAttempts != null && (maxAttempts < 1 || maxAttempts > 100)) {
            throw new IllegalArgumentException("maxAttempts must be between 1 and 100");
        }
    }

    /**
     * Creates a request that runs now, with the default number of attempts and no key.
     *
     * @param type a valid type
     * @param payload the input or {@code null}
     * @return the request
     */
    public static JobRequest of(final String type, final @Nullable Object payload) {
        return new JobRequest(type, payload, null, null, null);
    }

    /**
     * Returns this request with a key.
     *
     * @param newKey the key
     * @return a copy with the key
     */
    public JobRequest withKey(final String newKey) {
        return new JobRequest(type, payload, newKey, runAt, maxAttempts);
    }

    /**
     * Returns this request due at a later time.
     *
     * @param newRunAt when the job is due
     * @return a copy with the time
     */
    public JobRequest withRunAt(final Instant newRunAt) {
        return new JobRequest(type, payload, key, newRunAt, maxAttempts);
    }

    /**
     * Returns this request with a number of attempts.
     *
     * @param newMaxAttempts between 1 and 100
     * @return a copy with the number
     */
    public JobRequest withMaxAttempts(final int newMaxAttempts) {
        return new JobRequest(type, payload, key, runAt, newMaxAttempts);
    }

    static String requireValidType(final String type) {
        Objects.requireNonNull(type, "type must not be null");
        if (!TYPE.matcher(type).matches()) {
            throw new IllegalArgumentException("Invalid job type: " + type);
        }
        return type;
    }
}
