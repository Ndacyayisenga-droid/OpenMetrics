package com.openmetrics.organizations;

import com.openmetrics.FieldError;
import com.openmetrics.ValidationFailedException;
import com.openmetrics.identity.IdentityProviderAdmin.SecondFactor;
import com.openmetrics.identity.SecondFactors;
import com.openmetrics.organizations.OrganizationRepository.MemberOrganization;
import com.openmetrics.plans.Entitlements;
import com.openmetrics.plans.Feature;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Changes an organization's settings; for its owners. Requiring two-factor authentication needs a plan that includes
 * it ({@link Feature#REQUIRE_MFA}). It is refused while the owner has no second factor themselves, so they do not lock
 * themselves out, and while Open Metrics cannot ask the identity provider, so it could not be enforced. A change publishes {@link OrganizationMfaRequirementChanged}.
 */
@Service
class OrganizationSettings {

    static final String CALLER_WITHOUT_MFA =
            "Set up two-factor authentication for your own account before you require it.";

    static final String MFA_CHECK_UNAVAILABLE = "Two-factor authentication cannot be required, because Open Metrics "
            + "cannot check the identity provider's sign-in methods.";

    static final String PLAN_WITHOUT_MFA = "Your plan does not include requiring two-factor authentication.";

    private final Authorization authorization;

    private final OrganizationRepository organizations;

    private final SecondFactors secondFactors;

    private final ApplicationEventPublisher events;

    private final Entitlements entitlements;

    OrganizationSettings(final Authorization authorization, final OrganizationRepository organizations,
            final SecondFactors secondFactors, final ApplicationEventPublisher events,
            final Entitlements entitlements) {
        this.entitlements = Objects.requireNonNull(entitlements, "entitlements must not be null");
        this.authorization = Objects.requireNonNull(authorization, "authorization must not be null");
        this.organizations = Objects.requireNonNull(organizations, "organizations must not be null");
        this.secondFactors = Objects.requireNonNull(secondFactors, "secondFactors must not be null");
        this.events = Objects.requireNonNull(events, "events must not be null");
    }

    /**
     * Changes the settings sent.
     *
     * @param userId the caller
     * @param organizationId the organization
     * @param requireMfa whether members must have two-factor authentication; {@code null} (an empty change) is refused
     * @return the organization afterwards
     * @throws ValidationFailedException if nothing is sent
     */
    @Transactional
    MemberOrganization update(final UUID userId, final UUID organizationId, final @Nullable Boolean requireMfa) {
        authorization.authorize(userId, organizationId, OrganizationRole::canManageOrganization);
        if (requireMfa == null) {
            throw new ValidationFailedException(new FieldError("", "required", "Send require_mfa."));
        }
        if (requireMfa) {
            if (!entitlements.allows(organizationId, Feature.REQUIRE_MFA)) {
                throw new MfaRequirementConflictException(PLAN_WITHOUT_MFA);
            }
            final SecondFactor own = secondFactors.check(userId);
            if (own == SecondFactor.UNKNOWN) {
                throw new MfaRequirementConflictException(MFA_CHECK_UNAVAILABLE);
            }
            if (own == SecondFactor.MISSING) {
                throw new MfaRequirementConflictException(CALLER_WITHOUT_MFA);
            }
        }
        if (organizations.updateRequireMfa(organizationId, requireMfa)) {
            events.publishEvent(new OrganizationMfaRequirementChanged(organizationId, userId, requireMfa));
        }
        return organizations.find(userId, organizationId).orElseThrow(OrganizationNotFoundException::new);
    }
}
