package com.openmetrics.jobs;

import java.util.Locale;

/** Where a job is in its life: {@code queued} → {@code running} → {@code succeeded} or {@code failed}. */
public enum JobStatus {
    /** Waiting until it is due and a worker claims it; also between two attempts. */
    QUEUED,
    /** Claimed by a worker, which runs it. */
    RUNNING,
    /** Its handler finished without an exception. */
    SUCCEEDED,
    /** Every attempt failed. */
    FAILED,
    /** Cancelled while it was queued. */
    CANCELLED;

    /**
     * Returns the value stored in the {@code jobs.status} column.
     *
     * @return the lower-case name
     */
    public String value() {
        return name().toLowerCase(Locale.ROOT);
    }

    /**
     * Returns whether the job is done and will not run again.
     *
     * @return {@code true} for {@link #SUCCEEDED}, {@link #FAILED} and {@link #CANCELLED}
     */
    public boolean finished() {
        return this == SUCCEEDED || this == FAILED || this == CANCELLED;
    }

    static JobStatus of(final String value) {
        return valueOf(value.toUpperCase(Locale.ROOT));
    }
}
