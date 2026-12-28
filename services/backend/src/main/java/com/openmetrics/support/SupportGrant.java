package com.openmetrics.support;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Read-only access of staff to an organization's analytics, granted by an owner (table {@code support_grants}).
 *
 * @param id the grant
 * @param organizationId the organization
 * @param siteId the site staff may see, or null for every site of the organization
 * @param note why access was granted, or null
 * @param grantedBy the owner who granted it
 * @param createdAt when it was granted
 * @param expiresAt when it ends by itself
 * @param revokedAt when an owner ended it early, or null
 * @param views how often staff viewed data through it
 * @param lastViewedAt when staff last viewed data through it, or null
 */
public record SupportGrant(UUID id, UUID organizationId, @Nullable UUID siteId, @Nullable String note, UUID grantedBy,
        Instant createdAt, Instant expiresAt, @Nullable Instant revokedAt, int views, @Nullable Instant lastViewedAt) {

    /** Checks that the required values are present. */
    public SupportGrant {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        Objects.requireNonNull(grantedBy, "grantedBy must not be null");
        Objects.requireNonNull(createdAt, "createdAt must not be null");
        Objects.requireNonNull(expiresAt, "expiresAt must not be null");
    }

    /**
     * Whether staff may see data through the grant at a moment.
     *
     * @param now the moment
     * @return {@code true} if it was granted before, has not expired and was not revoked
     */
    public boolean inForce(final Instant now) {
        Objects.requireNonNull(now, "now must not be null");
        return revokedAt == null && !now.isBefore(createdAt) && now.isBefore(expiresAt);
    }

    /**
     * Whether the grant covers a site.
     *
     * @param site the site, of the grant's organization
     * @return {@code true} for a grant of every site, or of this one
     */
    public boolean covers(final UUID site) {
        Objects.requireNonNull(site, "site must not be null");
        return siteId == null || siteId.equals(site);
    }
}
