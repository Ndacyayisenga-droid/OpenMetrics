package com.openmetrics.organizations;

import java.util.Objects;
import java.util.UUID;

/**
 * Published in the transaction that renamed an organization, for the audit log. The names are left out: the audit log
 * keeps no free text that could be personal data.
 *
 * @param organizationId the organization
 * @param userId the owner who renamed it
 */
public record OrganizationRenamed(UUID organizationId, UUID userId) {

    /**
     * Creates the event.
     *
     * @param organizationId the organization
     * @param userId the owner who renamed it
     */
    public OrganizationRenamed {
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        Objects.requireNonNull(userId, "userId must not be null");
    }
}
