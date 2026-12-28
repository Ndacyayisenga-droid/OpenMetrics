package com.openmetrics.support;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Event collection stopped by staff for abuse (table {@code suspensions}).
 *
 * @param id the suspension
 * @param organizationId the organization
 * @param siteId the suspended site, or null when every site of the organization is suspended
 * @param reason why, for staff only
 * @param notice what the owners were told
 * @param abuseFlagId the abuse flag it acts on, or null
 * @param createdBy the staff member who suspended
 * @param createdAt when
 * @param liftedBy the staff member who lifted it, or null while in force
 * @param liftedAt when it was lifted, or null while in force
 * @param liftReason why it was lifted, or null while in force
 */
public record Suspension(UUID id, UUID organizationId, @Nullable UUID siteId, String reason, String notice,
        @Nullable UUID abuseFlagId, String createdBy, Instant createdAt, @Nullable String liftedBy,
        @Nullable Instant liftedAt, @Nullable String liftReason) {

    /** Checks that the required values are present. */
    public Suspension {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        Objects.requireNonNull(reason, "reason must not be null");
        Objects.requireNonNull(notice, "notice must not be null");
        Objects.requireNonNull(createdBy, "createdBy must not be null");
        Objects.requireNonNull(createdAt, "createdAt must not be null");
    }

    /**
     * Whether the suspension is in force.
     *
     * @return {@code true} until it is lifted
     */
    public boolean inForce() {
        return liftedAt == null;
    }
}
