package com.openmetrics.organizations;

import java.util.Objects;
import java.util.UUID;

/**
 * Published, in the creating transaction, when a user creates another organization ({@code createOrganization}); not
 * for the personal organization created at sign-up.
 *
 * @param organizationId the new organization
 * @param userId the user who created it, its owner
 */
public record OrganizationCreated(UUID organizationId, UUID userId) {

    /**
     * Creates the event.
     *
     * @param organizationId the new organization
     * @param userId its creator
     */
    public OrganizationCreated {
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        Objects.requireNonNull(userId, "userId must not be null");
    }
}
