package com.openmetrics.organizations;

import com.openmetrics.PageCursor;
import com.openmetrics.api.OrganizationsApi;
import com.openmetrics.api.model.DeletionRequest;
import com.openmetrics.api.model.Organization;
import com.openmetrics.api.model.OrganizationCreate;
import com.openmetrics.api.model.OrganizationPage;
import com.openmetrics.api.model.OrganizationUpdate;
import com.openmetrics.api.model.Role;
import com.openmetrics.identity.UserProfiles;
import com.openmetrics.organizations.OrganizationRepository.MemberOrganization;
import java.net.URI;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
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

    private final OrganizationCreation creation;

    private final OrganizationSettings settings;

    private final OrganizationDeletion deletion;

    OrganizationsController(final UserProfiles userProfiles, final OrganizationRepository organizations,
            final OrganizationCreation creation, final OrganizationSettings settings,
            final OrganizationDeletion deletion) {
        this.userProfiles = Objects.requireNonNull(userProfiles, "userProfiles must not be null");
        this.organizations = Objects.requireNonNull(organizations, "organizations must not be null");
        this.creation = Objects.requireNonNull(creation, "creation must not be null");
        this.settings = Objects.requireNonNull(settings, "settings must not be null");
        this.deletion = Objects.requireNonNull(deletion, "deletion must not be null");
    }

    @Override
    public ResponseEntity<Organization> createOrganization(final OrganizationCreate organizationCreate,
            final @Nullable String idempotencyKey) {
        final MemberOrganization created = creation.create(userProfiles.current().id(), organizationCreate.name());
        return ResponseEntity.created(URI.create("/api/v1/organizations/" + created.id())).body(organization(created));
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

    @Override
    public ResponseEntity<Organization> updateOrganization(final UUID organizationId,
            final OrganizationUpdate organizationUpdate, final @Nullable String idempotencyKey) {
        return ResponseEntity.ok(organization(settings.update(userProfiles.current().id(), organizationId,
                organizationUpdate.name(), organizationUpdate.requireMfa())));
    }

    @Override
    public ResponseEntity<DeletionRequest> deleteOrganization(final UUID organizationId,
            final @Nullable String idempotencyKey) {
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(deletion.request(userProfiles.current().id(), organizationId));
    }

    private static Organization organization(final MemberOrganization organization) {
        return new Organization(organization.id(), organization.name(), Role.fromValue(organization.role().value()),
                organization.requireMfa(), organization.createdAt().atOffset(ZoneOffset.UTC));
    }
}
