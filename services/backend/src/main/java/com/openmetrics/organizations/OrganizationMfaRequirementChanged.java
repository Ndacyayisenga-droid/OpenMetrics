package com.openmetrics.organizations;

import java.util.Objects;
import java.util.UUID;

/**
 * Published in the transaction that changed whether an organization requires two-factor authentication, for the
 * audit log.
 *
 * @param organizationId the organization
 * @param userId the owner who changed it
 * @param requireMfa the new setting
 */
public record OrganizationMfaRequirementChanged(UUID organizationId, UUID userId, boolean requireMfa) {

    /**
     * Creates the event.
     *
     * @param organizationId the organization
     * @param userId the owner who changed it
     * @param requireMfa the new setting
     */
    public OrganizationMfaRequirementChanged {
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        Objects.requireNonNull(userId, "userId must not be null");
    }
}
