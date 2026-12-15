package com.openelements.openmetrics.organizations;

import com.openelements.openmetrics.PageCursor;
import com.openelements.openmetrics.api.OrganizationsApi;
import com.openelements.openmetrics.api.model.Organization;
import com.openelements.openmetrics.api.model.OrganizationPage;
import com.openelements.openmetrics.api.model.Role;
import com.openelements.openmetrics.identity.UserProfiles;
import com.openelements.openmetrics.organizations.OrganizationRepository.MemberOrganization;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Organizations endpoints of the contract ({@link OrganizationsApi}): the caller's organizations, with the
 * caller's role in each. Organizations the caller does not belong to are answered with {@code 404}.
 */
@RestController
class OrganizationsController implements OrganizationsApi {

    private final UserProfiles userProfiles;

    private final OrganizationRepository organizations;

    OrganizationsController(final UserProfiles userProfiles, final OrganizationRepository organizations) {
        this.userProfiles = Objects.requireNonNull(userProfiles, "userProfiles must not be null");
        this.organizations = Objects.requireNonNull(organizations, "organizations must not be null");
    }

    @Override
    public ResponseEntity<OrganizationPage> listOrganizations(final Integer limit, final @Nullable String cursor) {
        final Instant now = Instant.now();
        final UUID afterId = cursor == null ? null : PageCursor.parse(cursor, now).lastId();
        // One more than asked for tells whether there is a next page.
        final List<MemberOrganization> rows = organizations.list(userProfiles.current().id(), afterId, limit + 1);
        final List<MemberOrganization> page = rows.subList(0, Math.min(limit, rows.size()));
        final String nextCursor = rows.size() > limit ? new PageCursor(page.getLast().id(), now).encode() : null;
        return ResponseEntity.ok(new OrganizationPage(page.stream().map(OrganizationsController::organization).toList(),
                nextCursor));
    }

    @Override
    public ResponseEntity<Organization> getOrganization(final UUID organizationId) {
        return organizations.find(userProfiles.current().id(), organizationId)
                .map(organization -> ResponseEntity.ok(organization(organization)))
                .orElseThrow(OrganizationNotFoundException::new);
    }

    private static Organization organization(final MemberOrganization organization) {
        return new Organization(organization.id(), organization.name(), Role.fromValue(organization.role().value()),
                organization.createdAt().atOffset(ZoneOffset.UTC));
    }
}
