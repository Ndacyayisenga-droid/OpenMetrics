package com.openmetrics.identity;

import com.openmetrics.api.model.DeletionRequest;
import java.util.UUID;

/**
 * Starts the deletion of a user's account ({@code DELETE /api/v1/me}). Implemented by the module that owns the
 * deletion lifecycle, so this module does not depend on it.
 */
public interface AccountDeletion {

    /**
     * Requests the deletion of the user's account and blocks the account at once.
     *
     * @param userId the user, who deletes their own account
     * @return the deletion request
     */
    DeletionRequest request(UUID userId);
}
