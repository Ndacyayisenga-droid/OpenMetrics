package com.openmetrics.privacy;

import java.util.Arrays;
import java.util.Set;

/**
 * The states of a deletion request (docs/ARCHITECTURE.md section 9.2), as stored in {@code deletion_requests.status}:
 * {@code requested → scheduled → running → verifying → completed}, or {@code failed} (retried by running again) or
 * {@code cancelled} (only before {@code running}). {@code completed} and {@code cancelled} are final.
 */
public enum DeletionStatus {

    /** Recorded; the data is already invisible and the keys disabled. */
    REQUESTED("requested"),
    /** The site's open usage days are closed; waiting for the deletion job. */
    SCHEDULED("scheduled"),
    /** The deletion job is deleting the data in each store. */
    RUNNING("running"),
    /** The data is deleted; checking that no rows remain. */
    VERIFYING("verifying"),
    /** No rows remain in any live store. */
    COMPLETED("completed"),
    /** A store could not be cleaned; retried, then handled by the operator. */
    FAILED("failed"),
    /** Stopped before anything was deleted. */
    CANCELLED("cancelled");

    private final String stored;

    DeletionStatus(final String stored) {
        this.stored = stored;
    }

    /**
     * Returns the value stored in {@code deletion_requests.status} and shown by the API.
     *
     * @return the stored value
     */
    public String stored() {
        return stored;
    }

    /**
     * Returns the status with the stored value.
     *
     * @param stored the stored value
     * @return the status
     * @throws IllegalArgumentException if no status has this value
     */
    public static DeletionStatus of(final String stored) {
        return Arrays.stream(values()).filter(status -> status.stored.equals(stored)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown deletion status: " + stored));
    }

    /**
     * Returns whether a request in this status may move to the other one.
     *
     * @param next the status to move to
     * @return whether the transition is allowed
     */
    public boolean canMoveTo(final DeletionStatus next) {
        return switch (this) {
            case REQUESTED -> Set.of(SCHEDULED, CANCELLED).contains(next);
            case SCHEDULED -> Set.of(RUNNING, CANCELLED).contains(next);
            case RUNNING -> Set.of(VERIFYING, FAILED).contains(next);
            case VERIFYING -> Set.of(COMPLETED, FAILED).contains(next);
            case FAILED -> next == RUNNING;
            case COMPLETED, CANCELLED -> false;
        };
    }
}
