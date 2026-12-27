package com.openmetrics.privacy;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A request to delete data (PostgreSQL {@code deletion_requests}).
 *
 * @param id the request's ID
 * @param scope {@code account}, {@code site} or {@code data}
 * @param requestedBy the user who asked; for an account deletion also the account being deleted
 * @param organizationId the site's organization, or {@code null} for an account deletion
 * @param siteId the site whose data is deleted, or {@code null} for an account deletion
 * @param status the request's state
 * @param requestedAt when the request was made
 * @param deleteBy the promised deadline for deletion from live systems
 * @param completedAt when deletion from live systems was verified, or {@code null}
 * @param cancelledAt when the request was cancelled, or {@code null}
 * @param criteria what a {@code data} deletion deletes; {@code null} for the other scopes
 */
public record DeletionRequest(UUID id, String scope, UUID requestedBy, @Nullable UUID organizationId,
        @Nullable UUID siteId, DeletionStatus status, Instant requestedAt, Instant deleteBy, @Nullable Instant completedAt,
        @Nullable Instant cancelledAt, @Nullable DataCriteria criteria) {

    /** The scope of a deletion of part of a site's data. */
    public static final String DATA = "data";

    /**
     * Checks that the required values are present.
     */
    public DeletionRequest {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(scope, "scope must not be null");
        Objects.requireNonNull(requestedBy, "requestedBy must not be null");
        Objects.requireNonNull(status, "status must not be null");
        Objects.requireNonNull(requestedAt, "requestedAt must not be null");
        Objects.requireNonNull(deleteBy, "deleteBy must not be null");
        if (DATA.equals(scope) != (criteria != null)) {
            throw new IllegalArgumentException("A data deletion, and only a data deletion, has criteria");
        }
    }

    /**
     * Creates a request without criteria: an account or a site deletion.
     *
     * @param id the request's ID
     * @param scope {@code account} or {@code site}
     * @param requestedBy the user who asked
     * @param organizationId the site's organization, or {@code null}
     * @param siteId the site, or {@code null}
     * @param status the request's state
     * @param requestedAt when the request was made
     * @param deleteBy the promised deadline
     * @param completedAt when deletion was verified, or {@code null}
     * @param cancelledAt when the request was cancelled, or {@code null}
     */
    public DeletionRequest(final UUID id, final String scope, final UUID requestedBy, final @Nullable UUID organizationId,
            final @Nullable UUID siteId, final DeletionStatus status, final Instant requestedAt, final Instant deleteBy,
            final @Nullable Instant completedAt, final @Nullable Instant cancelledAt) {
        this(id, scope, requestedBy, organizationId, siteId, status, requestedAt, deleteBy, completedAt, cancelledAt,
                null);
    }

    /**
     * Returns whether this deletes part of a site's data.
     *
     * @return whether the scope is {@code data}
     */
    public boolean isData() {
        return criteria != null;
    }

    /**
     * Returns the request as the contract's {@code DeletionRequest}.
     *
     * @return the API representation
     */
    public com.openmetrics.api.model.DeletionRequest toApi() {
        return new com.openmetrics.api.model.DeletionRequest(
                id,
                com.openmetrics.api.model.DeletionRequest.ScopeEnum.fromValue(scope),
                siteId,
                criteria == null ? null : criteria.toApi(),
                com.openmetrics.api.model.DeletionRequest.StatusEnum.fromValue(status.stored()),
                requestedAt.atOffset(ZoneOffset.UTC),
                deleteBy.atOffset(ZoneOffset.UTC),
                completedAt == null ? null : completedAt.atOffset(ZoneOffset.UTC));
    }
}
