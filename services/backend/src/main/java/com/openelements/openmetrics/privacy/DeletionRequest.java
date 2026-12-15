package com.openelements.openmetrics.privacy;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A request to delete data (PostgreSQL {@code deletion_requests}).
 *
 * @param id the request's ID
 * @param scope {@code account} or {@code site}
 * @param siteId the deleted site, or {@code null} for an account deletion
 * @param status {@code requested}, {@code scheduled}, {@code running}, {@code verifying}, {@code completed},
 *     {@code failed} or {@code cancelled}
 * @param requestedAt when the request was made
 * @param deleteBy the promised deadline for deletion from live systems
 * @param completedAt when deletion from live systems was verified, or {@code null}
 */
public record DeletionRequest(UUID id, String scope, @Nullable UUID siteId, String status, Instant requestedAt,
        Instant deleteBy, @Nullable Instant completedAt) {

    /**
     * Creates a deletion request.
     *
     * @param id the ID
     * @param scope the scope
     * @param siteId the site, or {@code null}
     * @param status the status
     * @param requestedAt when it was requested
     * @param deleteBy the deadline
     * @param completedAt when it was completed, or {@code null}
     */
    public DeletionRequest {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(scope, "scope must not be null");
        Objects.requireNonNull(status, "status must not be null");
        Objects.requireNonNull(requestedAt, "requestedAt must not be null");
        Objects.requireNonNull(deleteBy, "deleteBy must not be null");
    }
}
