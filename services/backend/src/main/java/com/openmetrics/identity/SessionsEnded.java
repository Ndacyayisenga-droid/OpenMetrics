package com.openmetrics.identity;

import java.util.Objects;
import java.util.UUID;

/**
 * Published when a user ended sessions of theirs at the identity provider, for the audit log.
 *
 * @param userId the user
 * @param count how many sessions were ended
 */
public record SessionsEnded(UUID userId, int count) {

    /**
     * Creates the event.
     *
     * @param userId the user
     * @param count how many sessions were ended, at least one
     */
    public SessionsEnded {
        Objects.requireNonNull(userId, "userId must not be null");
        if (count < 1) {
            throw new IllegalArgumentException("count must be at least 1");
        }
    }
}
