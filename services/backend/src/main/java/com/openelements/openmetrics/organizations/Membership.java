package com.openelements.openmetrics.organizations;

import java.util.Objects;
import java.util.UUID;

/**
 * A user's membership in an organization: the result of an authorization decision. Modules take the
 * organization ID for their queries from here, never directly from the request (docs/ARCHITECTURE.md, section 5.5).
 *
 * @param organizationId the organization
 * @param userId the member
 * @param role the member's role
 */
public record Membership(UUID organizationId, UUID userId, OrganizationRole role) {

    /**
     * Creates a membership.
     *
     * @param organizationId the organization
     * @param userId the member
     * @param role the role
     */
    public Membership {
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        Objects.requireNonNull(userId, "userId must not be null");
        Objects.requireNonNull(role, "role must not be null");
    }
}
