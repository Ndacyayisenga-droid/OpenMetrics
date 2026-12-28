package com.openmetrics.organizations;

import com.openmetrics.identity.IdentityProviderAdmin.SecondFactor;
import com.openmetrics.identity.SecondFactors;
import com.openmetrics.identity.Terms;
import com.openmetrics.organizations.OrganizationRepository.Access;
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
 * "Authorization"). A member of an organization that requires two-factor authentication who has no second factor
 * gets {@code 403 mfa_required}. A member who has not accepted the current terms of service gets
 * {@code 403 terms_not_accepted} ({@link Terms}). Typical use, with a decision of {@link OrganizationRole}:
 *
 * <pre>{@code
 * Membership membership = authorization.authorize(userId, organizationId, OrganizationRole::canManageSite);
 * // query with membership.organizationId()
 * }</pre>
 */
@Service
public class Authorization {

    private final OrganizationRepository organizations;

    private final SecondFactors secondFactors;

    private final Terms terms;

    Authorization(final OrganizationRepository organizations, final SecondFactors secondFactors, final Terms terms) {
        this.organizations = Objects.requireNonNull(organizations, "organizations must not be null");
        this.secondFactors = Objects.requireNonNull(secondFactors, "secondFactors must not be null");
        this.terms = Objects.requireNonNull(terms, "terms must not be null");
    }

    /**
     * Returns the user's membership in the organization if the decision allows the user's role, if the user accepted
     * the current terms of service, and if the user has a second factor when the organization requires two-factor
     * authentication.
     *
     * @param userId the user
     * @param organizationId the organization
     * @param decision the decision, for example {@link OrganizationRole#canManageSite()}
     * @return the membership
     * @throws OrganizationNotFoundException if the user is not a member or the organization does not exist
     * @throws TermsNotAcceptedException if the user has not accepted the current terms of service
     * @throws MfaRequiredException if the organization requires two-factor authentication and the user has none
     * @throws PermissionDeniedException if the user's role does not allow the action
     */
    public Membership authorize(final UUID userId, final UUID organizationId,
            final Predicate<OrganizationRole> decision) {
        return authorize(userId, organizationId, decision, true);
    }

    /**
     * Like {@link #authorize}, but without the checks for the terms of service and two-factor authentication: for
     * what a member must be able to do without them, such as leaving the organization.
     *
     * @param userId the user
     * @param organizationId the organization
     * @param decision the decision
     * @return the membership
     * @throws OrganizationNotFoundException if the user is not a member or the organization does not exist
     * @throws PermissionDeniedException if the user's role does not allow the action
     */
    public Membership authorizeWithoutMfa(final UUID userId, final UUID organizationId,
            final Predicate<OrganizationRole> decision) {
        return authorize(userId, organizationId, decision, false);
    }

    private Membership authorize(final UUID userId, final UUID organizationId,
            final Predicate<OrganizationRole> decision, final boolean checkMfa) {
        Objects.requireNonNull(userId, "userId must not be null");
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        Objects.requireNonNull(decision, "decision must not be null");
        final Access access = organizations.findAccess(userId, organizationId)
                .orElseThrow(OrganizationNotFoundException::new);
        // Without admin access to the provider the answer is unknown: let the member in rather than lock everyone
        // out (requiring it is refused then, see OrganizationsController).
        if (checkMfa && !terms.accepted(userId)) {
            throw new TermsNotAcceptedException();
        }
        if (checkMfa && access.requireMfa() && secondFactors.check(userId) == SecondFactor.MISSING) {
            throw new MfaRequiredException();
        }
        if (!decision.test(access.role())) {
            throw new PermissionDeniedException();
        }
        return new Membership(organizationId, userId, access.role());
    }
}
