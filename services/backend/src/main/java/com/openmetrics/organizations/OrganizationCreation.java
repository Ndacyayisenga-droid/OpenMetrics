package com.openmetrics.organizations;

import com.openmetrics.FieldError;
import com.openmetrics.ValidationFailedException;
import com.openmetrics.organizations.OrganizationRepository.MemberOrganization;
import java.util.Objects;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creates further organizations for a user, who becomes their owner: for example one per client. A user owns at most
 * {@link #MAX_OWNED} organizations, counting every organization they are an owner of.
 */
@Service
class OrganizationCreation {

    /** The most organizations a user may own. */
    static final int MAX_OWNED = 20;

    private static final int MAX_NAME_LENGTH = 100;

    private final OrganizationRepository organizations;

    private final ApplicationEventPublisher events;

    OrganizationCreation(final OrganizationRepository organizations, final ApplicationEventPublisher events) {
        this.organizations = Objects.requireNonNull(organizations, "organizations must not be null");
        this.events = Objects.requireNonNull(events, "events must not be null");
    }

    /**
     * Creates an organization with the user as its owner.
     *
     * @param userId the user
     * @param name the name, stripped of leading and trailing spaces
     * @return the new organization, with the user's role
     * @throws ValidationFailedException if the name is blank or too long
     * @throws OrganizationLimitException if the user already owns {@link #MAX_OWNED} organizations
     */
    @Transactional
    MemberOrganization create(final UUID userId, final String name) {
        Objects.requireNonNull(userId, "userId must not be null");
        final String stripped = Objects.requireNonNull(name, "name must not be null").strip();
        if (stripped.isEmpty() || stripped.length() > MAX_NAME_LENGTH) {
            throw new ValidationFailedException(new FieldError("/name", stripped.isEmpty() ? "required" : "too_long",
                    "Enter a name of 1 to 100 characters."));
        }
        // Locks the user's row, so two concurrent requests cannot both pass the limit.
        organizations.lockUser(userId);
        if (organizations.ownedCount(userId) >= MAX_OWNED) {
            throw new OrganizationLimitException("You own " + MAX_OWNED
                    + " organizations, the most one person can own. Delete one or make someone else its owner first.");
        }
        final UUID organizationId = organizations.createWithOwner(userId, stripped);
        events.publishEvent(new OrganizationCreated(organizationId, userId));
        return organizations.find(userId, organizationId).orElseThrow();
    }
}
