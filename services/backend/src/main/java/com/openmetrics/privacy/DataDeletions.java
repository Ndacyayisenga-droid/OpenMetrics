package com.openmetrics.privacy;

import com.openmetrics.FieldError;
import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.ValidationFailedException;
import com.openmetrics.api.model.DeletionCriteria;
import com.openmetrics.organizations.Authorization;
import com.openmetrics.organizations.OrganizationNotFoundException;
import com.openmetrics.organizations.OrganizationRole;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Predicate;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Deletions of part of a site's data through the Management API (scope {@code data}, docs/ARCHITECTURE.md section
 * 9.2): owners and admins create them, every member of the site's organization reads them. A site has at most
 * {@value #MAX_OPEN} open data deletions, so the daily deletion run stays bounded.
 */
@Service
@OnlyInRoles(Role.APP)
class DataDeletions {

    /** The most open data deletions of one site. */
    static final int MAX_OPEN = 20;

    private final DeletionRequests requests;

    private final Authorization authorization;

    DataDeletions(final DeletionRequests requests, final Authorization authorization) {
        this.requests = Objects.requireNonNull(requests, "requests must not be null");
        this.authorization = Objects.requireNonNull(authorization, "authorization must not be null");
    }

    /**
     * Requests the deletion of a site's events that match the criteria.
     *
     * @param userId the user who asks; an owner or admin of the site's organization
     * @param siteId the site
     * @param body the criteria from the request body
     * @return the request
     * @throws ValidationFailedException if no criterion is given, the dates are reversed or a property has no value
     * @throws DeletionRequestNotFoundException if the user cannot see the site
     * @throws com.openmetrics.organizations.PermissionDeniedException if the user is a viewer
     * @throws DataDeletionConflictException if the site already has {@value #MAX_OPEN} open data deletions
     */
    @Transactional
    DeletionRequest request(final UUID userId, final UUID siteId, final DeletionCriteria body) {
        final DataCriteria criteria = validated(body);
        final UUID organizationId = requests.lockActiveSite(siteId).orElseThrow(DataDeletions::siteNotFound);
        authorize(userId, organizationId, OrganizationRole::canManageSite);
        if (requests.openDataDeletions(siteId) >= MAX_OPEN) {
            throw new DataDeletionConflictException("The site already has " + MAX_OPEN
                    + " open deletion requests. Wait until one is completed.");
        }
        return requests.requestDataDeletion(userId, organizationId, siteId, criteria);
    }

    /**
     * Returns a page of a site's data deletions, newest first.
     *
     * @param userId the user who asks; a member of the site's organization
     * @param siteId the site
     * @param afterId the last request of the previous page, or {@code null}
     * @param now the current time
     * @param limit the most requests to return
     * @return the requests
     * @throws DeletionRequestNotFoundException if the user cannot see the site
     */
    List<DeletionRequest> list(final UUID userId, final UUID siteId, final @Nullable UUID afterId, final Instant now,
            final int limit) {
        final UUID organizationId = requests.activeSiteOrganization(siteId).orElseThrow(DataDeletions::siteNotFound);
        authorize(userId, organizationId, OrganizationRole::canReadSite);
        return requests.dataDeletions(siteId, afterId, now.minus(DeletionRequestsController.VISIBLE_AFTER_END), limit);
    }

    private void authorize(final UUID userId, final UUID organizationId,
            final Predicate<OrganizationRole> allowed) {
        try {
            authorization.authorize(userId, organizationId, allowed);
        } catch (final OrganizationNotFoundException exception) {
            throw siteNotFound();
        }
    }

    /** The criteria, after the checks the contract's formats cannot express. */
    static DataCriteria validated(final DeletionCriteria body) {
        final List<FieldError> errors = new ArrayList<>();
        if (body.environment() == null && body.from() == null && body.to() == null && body.eventName() == null
                && body.property() == null) {
            errors.add(new FieldError("", "required", "Give at least one criterion: environment, from, to, "
                    + "event_name or property. To delete all of a site's data, delete the site."));
        }
        if (body.from() != null && body.to() != null && body.from().isAfter(body.to())) {
            errors.add(new FieldError("/to", "out_of_range", "Must be on or after from."));
        }
        if (body.property() != null && (body.property().value() == null || body.property().value().isEmpty())) {
            errors.add(new FieldError("/property/value", "required", "Give the value whose events are deleted."));
        }
        if (!errors.isEmpty()) {
            throw new ValidationFailedException(errors.toArray(FieldError[]::new));
        }
        return DataCriteria.fromApi(body);
    }

    private static DeletionRequestNotFoundException siteNotFound() {
        return new DeletionRequestNotFoundException("No site with this ID.");
    }
}
