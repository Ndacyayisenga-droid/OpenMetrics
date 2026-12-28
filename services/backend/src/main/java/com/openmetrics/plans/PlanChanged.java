package com.openmetrics.plans;

import java.util.Objects;
import java.util.UUID;

/**
 * Published when an organization moved to another plan, after the change was committed, so modules that depend on the
 * plan (for example the quotas of the usage module) can act at once.
 *
 * @param organizationId the organization
 * @param planId the plan it is on now
 */
public record PlanChanged(UUID organizationId, String planId) {

    /**
     * Checks the arguments.
     *
     * @throws NullPointerException if an argument is null
     */
    public PlanChanged {
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        Objects.requireNonNull(planId, "planId must not be null");
    }
}
