package com.openelements.openmetrics;

/**
 * The role an instance of the backend runs in (docs/ARCHITECTURE.md, section 5.3).
 *
 * <p>Each role enables only its modules, so ingestion or background jobs can later run on their
 * own instances by starting the same image with a different role. Configured with
 * {@code openmetrics.role} (environment variable {@code OPENMETRICS_ROLE}); values are matched
 * case-insensitively.
 */
public enum Role {

    /** Runs every module in one process. The only role used in Phase 1. */
    ALL,

    /** Serves the Management and Stats API for the dashboard. */
    APP,

    /** Serves the tracking endpoint ({@code /t/v1}) only. */
    INGEST,

    /** Runs background jobs only. */
    WORKER;

    /**
     * Returns whether an instance running in this role runs what the given role runs. {@link #ALL}
     * includes every role; any other role includes only itself.
     *
     * @param role the role to check
     * @return {@code true} if this role is {@link #ALL} or equal to {@code role}
     */
    public boolean includes(final Role role) {
        return this == ALL || this == role;
    }
}
