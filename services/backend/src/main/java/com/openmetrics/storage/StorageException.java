package com.openmetrics.storage;

import org.jspecify.annotations.Nullable;

/** Object storage could not be reached or refused a request; worth retrying. */
public class StorageException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     *
     * @param message what failed; never contains credentials or signed URLs
     * @param cause the cause, or {@code null}
     */
    public StorageException(final String message, final @Nullable Throwable cause) {
        super(message, cause);
    }
}
