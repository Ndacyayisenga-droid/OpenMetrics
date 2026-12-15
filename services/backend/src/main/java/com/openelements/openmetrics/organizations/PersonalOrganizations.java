package com.openelements.openmetrics.organizations;

import com.openelements.openmetrics.identity.UserProfileCreated;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Gives every new user a personal organization with the user as its owner (Phase 1: one organization per user).
 * Runs in the transaction that creates the user's profile, so a user never exists without an organization.
 * Users created before this existed got theirs from migration {@code V9__create_personal_organizations.sql},
 * which names them the same way.
 */
@Component
class PersonalOrganizations {

    /** {@code organizations.name} is at most 100 characters. */
    private static final int MAX_NAME_LENGTH = 100;

    /** The name when neither a display name nor the email's local part is usable. */
    private static final String FALLBACK_NAME = "Personal";

    private final OrganizationRepository organizations;

    PersonalOrganizations(final OrganizationRepository organizations) {
        this.organizations = Objects.requireNonNull(organizations, "organizations must not be null");
    }

    @EventListener
    void create(final UserProfileCreated event) {
        organizations.createWithOwner(event.userId(), nameFor(event.displayName(), event.email()));
    }

    /**
     * Names a personal organization after its owner: the display name, otherwise the email address's local part.
     *
     * @param displayName the owner's display name, or {@code null}
     * @param email the owner's email address
     * @return the name, at most 100 characters
     */
    static String nameFor(final @Nullable String displayName, final String email) {
        final int at = email.indexOf('@');
        final String localPart = at < 0 ? email : email.substring(0, at);
        final String name = displayName != null && !displayName.isBlank() ? displayName.strip()
                : !localPart.isBlank() ? localPart
                : FALLBACK_NAME;
        return name.length() > MAX_NAME_LENGTH ? name.substring(0, MAX_NAME_LENGTH) : name;
    }
}
