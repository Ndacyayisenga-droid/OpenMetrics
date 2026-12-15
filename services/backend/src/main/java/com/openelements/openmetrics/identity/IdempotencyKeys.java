package com.openelements.openmetrics.identity;

import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The {@code idempotency_keys} table: claims a user's key for a request, and stores or releases it when the
 * request has finished.
 */
@Repository
class IdempotencyKeys {

    private final JdbcTemplate jdbc;

    IdempotencyKeys(final JdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
    }

    /** What {@link #claim} found. */
    sealed interface Claim {
    }

    /** The key was free and is now claimed for this request: run it. */
    record Claimed() implements Claim {
    }

    /** The same request with this key is still running. */
    record Running() implements Claim {
    }

    /** The key was used for a different request. */
    record Reused() implements Claim {
    }

    /** The same request was already answered: replay this response. */
    record Completed(int status, @Nullable String contentType, @Nullable String location, byte[] body)
            implements Claim {

        Completed {
            body = body.clone();
        }

        @Override
        public byte[] body() {
            return body.clone();
        }

        @Override
        public boolean equals(final Object other) {
            return other instanceof final Completed that && status == that.status
                    && Objects.equals(contentType, that.contentType) && Objects.equals(location, that.location)
                    && Arrays.equals(body, that.body);
        }

        @Override
        public int hashCode() {
            return Objects.hash(status, contentType, location, Arrays.hashCode(body));
        }

        @Override
        public String toString() {
            return "Completed[status=" + status + ", contentType=" + contentType + ", location=" + location
                    + ", body=" + body.length + " bytes]";
        }
    }

    /**
     * Claims the key for a request, unless the user already used it within 24 hours. Each statement commits on
     * its own, so a concurrent request with the same key sees the claim at once.
     *
     * @param userId the user
     * @param key the {@code Idempotency-Key} header
     * @param requestHash SHA-256 of the request
     * @return what was found
     */
    Claim claim(final UUID userId, final String key, final byte[] requestHash) {
        // Expired keys, and claims whose request never finished within 5 minutes (for example after a crash).
        jdbc.update("""
                DELETE FROM idempotency_keys WHERE user_id = ?
                AND (expires_at <= now() OR (state = 'running' AND created_at < now() - interval '5 minutes'))
                """, userId);
        for (int attempt = 0; attempt < 2; attempt++) {
            final int inserted = jdbc.update("""
                    INSERT INTO idempotency_keys (user_id, key, request_hash) VALUES (?, ?, ?)
                    ON CONFLICT (user_id, key) DO NOTHING
                    """, userId, key, requestHash);
            if (inserted == 1) {
                return new Claimed();
            }
            final Optional<Claim> existing = jdbc.query("""
                    SELECT request_hash, state, response_status, response_content_type, response_location, response_body
                    FROM idempotency_keys WHERE user_id = ? AND key = ?
                    """, (row, number) -> {
                if (!Arrays.equals(row.getBytes("request_hash"), requestHash)) {
                    return (Claim) new Reused();
                }
                if ("running".equals(row.getString("state"))) {
                    return new Running();
                }
                final byte[] body = row.getBytes("response_body");
                return new Completed(row.getInt("response_status"), row.getString("response_content_type"),
                        row.getString("response_location"), body == null ? new byte[0] : body);
            }, userId, key).stream().findFirst();
            if (existing.isPresent()) {
                return existing.get();
            }
            // Released between the insert and the select: try once more.
        }
        return new Running();
    }

    /** Stores the response of a claimed request; repeats replay it until the key expires. */
    void complete(final UUID userId, final String key, final int status, final @Nullable String contentType,
            final @Nullable String location, final byte[] body) {
        jdbc.update("""
                UPDATE idempotency_keys SET state = 'completed', response_status = ?, response_content_type = ?,
                    response_location = ?, response_body = ?
                WHERE user_id = ? AND key = ? AND state = 'running'
                """, status, contentType, location, body, userId, key);
    }

    /** Gives up a claim, so the request can be sent again with the same key. */
    void release(final UUID userId, final String key) {
        jdbc.update("DELETE FROM idempotency_keys WHERE user_id = ? AND key = ? AND state = 'running'", userId, key);
    }
}
