package com.openmetrics.organizations;

import com.openmetrics.api.model.DeletionRequest;
import java.util.UUID;

/**
 * Starts the deletion of an organization ({@code DELETE /api/v1/organizations/{id}}). Implemented by the module that
 * owns the deletion lifecycle, so this module does not depend on it.
 */
public interface OrganizationDeletion {

    /**
     * Requests the deletion of an organization: its members lose access at once, and its sites are deleted before it.
     *
     * @param userId the user who asks, an owner of the organization
     * @param organizationId the organization
     * @return the deletion request
     */
    DeletionRequest request(UUID userId, UUID organizationId);
}
