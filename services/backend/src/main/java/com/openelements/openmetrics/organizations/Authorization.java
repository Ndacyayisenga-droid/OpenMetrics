package com.openelements.openmetrics.organizations;

import java.util.Objects;
import java.util.UUID;
import java.util.function.Predicate;
import org.springframework.stereotype.Service;

/**
 * Authorizes a user's access to an organization before any data access (docs/ARCHITECTURE.md, sections 5.5 and
 * 15.1). The published interface of the Organizations module for the other modules.
 *
 * <p>A user who is not a member gets {@code 404 not_found}, never {@code 403}, so organizations of others cannot be
 * discovered; a member whose role does not allow the action gets {@code 403 forbidden} (contracts/openapi.yaml,
 * "Authorization"). Typical use, with a decision of {@link OrganizationRole}:
 *
 * <pre>{@code
 * Membership membership = authorization.authorize(userId, organizationId, OrganizationRole::canManageSite);
 * // query with membership.organizationId()
 * }</pre>
 */
@Service
public class Authorization {

    private final OrganizationRepository organizations;

    Authorization(final OrganizationRepository organizations) {
        this.organizations = Objects.requireNonNull(organizations, "organizations must not be null");
    }

    /**
     * Returns the user's membership in the organization if the decision allows the user's role.
     *
     * @param userId the user
     * @param organizationId the organization
     * @param decision the decision, for example {@link OrganizationRole#canManageSite()}
     * @return the membership
     * @throws OrganizationNotFoundException if the user is not a member or the organization does not exist
     * @throws PermissionDeniedException if the user's role does not allow the action
     */
    public Membership authorize(final UUID userId, final UUID organizationId,
            final Predicate<OrganizationRole> decision) {
        Objects.requireNonNull(userId, "userId must not be null");
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        Objects.requireNonNull(decision, "decision must not be null");
        final OrganizationRole role = organizations.findRole(userId, organizationId)
                .orElseThrow(OrganizationNotFoundException::new);
        if (!decision.test(role)) {
            throw new PermissionDeniedException();
        }
        return new Membership(organizationId, userId, role);
    }
}
