package com.openmetrics.organizations;

import java.util.UUID;

/**
 * Tells whether an organization still pays for a plan. Implemented by the module that keeps the subscriptions, so the
 * modules that delete organizations do not depend on it: an organization is not deleted while its subscription would
 * go on charging the customer.
 */
public interface PaidSubscriptions {

    /**
     * Returns whether the organization has a subscription that renews: trialing, active or past due, and not set to end
     * at the end of its period.
     *
     * @param organizationId the organization
     * @return whether it renews
     */
    boolean renews(UUID organizationId);
}
