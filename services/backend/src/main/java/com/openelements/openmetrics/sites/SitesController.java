package com.openelements.openmetrics.sites;

import com.openelements.openmetrics.OnlyInRoles;
import com.openelements.openmetrics.PageCursor;
import com.openelements.openmetrics.Role;
import com.openelements.openmetrics.api.SitesApi;
import com.openelements.openmetrics.api.model.DeletionRequest;
import com.openelements.openmetrics.api.model.Site;
import com.openelements.openmetrics.api.model.SiteCreate;
import com.openelements.openmetrics.api.model.SitePage;
import com.openelements.openmetrics.api.model.SiteUpdate;
import com.openelements.openmetrics.identity.UserProfiles;
import com.openelements.openmetrics.sites.SiteRepository.StoredSite;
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
 * The Sites endpoints of the contract ({@link SitesApi}). The {@code Idempotency-Key} header is accepted but not yet
 * honoured: a repeated request is processed again.
 */
@RestController
@OnlyInRoles(Role.APP)
class SitesController implements SitesApi {

    private final UserProfiles userProfiles;

    private final SiteService sites;

    SitesController(final UserProfiles userProfiles, final SiteService sites) {
        this.userProfiles = Objects.requireNonNull(userProfiles, "userProfiles must not be null");
        this.sites = Objects.requireNonNull(sites, "sites must not be null");
    }

    @Override
    public ResponseEntity<SitePage> listSites(final UUID organizationId, final Integer limit,
            final @Nullable String cursor) {
        final Instant now = Instant.now();
        final UUID afterId = cursor == null ? null : PageCursor.parse(cursor, now).lastId();
        // One more than asked for tells whether there is a next page.
        final List<StoredSite> rows = sites.list(userProfiles.current().id(), organizationId, afterId, limit + 1);
        final List<StoredSite> page = rows.subList(0, Math.min(limit, rows.size()));
        final String nextCursor = rows.size() > limit ? new PageCursor(page.getLast().id(), now).encode() : null;
        return ResponseEntity.ok(new SitePage(page.stream().map(SitesController::site).toList(), nextCursor));
    }

    @Override
    public ResponseEntity<Site> createSite(final UUID organizationId, final SiteCreate siteCreate,
            final @Nullable String idempotencyKey) {
        final StoredSite site = sites.create(userProfiles.current().id(), organizationId, siteCreate.name(),
                siteCreate.timezone(), List.copyOf(siteCreate.hostnames()));
        return ResponseEntity.created(URI.create("/api/v1/sites/" + site.id())).body(site(site));
    }

    @Override
    public ResponseEntity<Site> getSite(final UUID siteId) {
        return ResponseEntity.ok(site(sites.get(userProfiles.current().id(), siteId)));
    }

    @Override
    public ResponseEntity<Site> updateSite(final UUID siteId, final SiteUpdate siteUpdate,
            final @Nullable String idempotencyKey) {
        return ResponseEntity.ok(site(sites.update(userProfiles.current().id(), siteId, siteUpdate.name(),
                siteUpdate.timezone())));
    }

    @Override
    public ResponseEntity<DeletionRequest> deleteSite(final UUID siteId, final @Nullable String idempotencyKey) {
        final com.openelements.openmetrics.privacy.DeletionRequest request =
                sites.requestDeletion(userProfiles.current().id(), siteId);
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .location(URI.create("/api/v1/deletion-requests/" + request.id()))
                .body(new DeletionRequest(
                        request.id(),
                        DeletionRequest.ScopeEnum.fromValue(request.scope()),
                        request.siteId(),
                        DeletionRequest.StatusEnum.fromValue(request.status()),
                        request.requestedAt().atOffset(ZoneOffset.UTC),
                        request.deleteBy().atOffset(ZoneOffset.UTC),
                        request.completedAt() == null ? null : request.completedAt().atOffset(ZoneOffset.UTC)));
    }

    private static Site site(final StoredSite site) {
        return new Site(site.id(), site.organizationId(), site.name(), site.timezone(), site.hostnames(),
                site.createdAt().atOffset(ZoneOffset.UTC), site.updatedAt().atOffset(ZoneOffset.UTC));
    }
}
