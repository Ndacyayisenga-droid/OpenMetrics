package com.openmetrics.sites;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.PageCursor;
import com.openmetrics.Role;
import com.openmetrics.api.SitesApi;
import com.openmetrics.api.model.DeletionRequest;
import com.openmetrics.api.model.PersonalDataGuard;
import com.openmetrics.api.model.ReportingCurrency;
import com.openmetrics.api.model.RetentionMonths;
import com.openmetrics.api.model.Site;
import com.openmetrics.api.model.SiteCreate;
import com.openmetrics.api.model.SitePage;
import com.openmetrics.api.model.SitePrivacy;
import com.openmetrics.api.model.SitePrivacyUpdate;
import com.openmetrics.api.model.SiteUpdate;
import com.openmetrics.identity.UserProfiles;
import com.openmetrics.sites.SiteRepository.StoredPrivacy;
import com.openmetrics.sites.SiteRepository.StoredSite;
import com.openmetrics.sites.trackingkeys.LocationPrecision;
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
 * The Sites endpoints of the contract ({@link SitesApi}). The {@code Idempotency-Key} header is handled before the
 * request gets here (identity module).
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
                siteCreate.timezone(), siteCreate.reportingCurrency() == null ? ReportingCurrency.EUR.getValue()
                        : siteCreate.reportingCurrency().getValue(), List.copyOf(siteCreate.hostnames()));
        return ResponseEntity.created(URI.create("/api/v1/sites/" + site.id())).body(site(site));
    }

    @Override
    public ResponseEntity<SitePrivacy> getSitePrivacy(final UUID siteId) {
        return ResponseEntity.ok(privacy(sites.privacy(userProfiles.current().id(), siteId)));
    }

    @Override
    public ResponseEntity<SitePrivacy> updateSitePrivacy(final UUID siteId, final SitePrivacyUpdate update,
            final @Nullable String idempotencyKey) {
        return ResponseEntity.ok(privacy(sites.updatePrivacy(userProfiles.current().id(), siteId,
                update.excludedPaths(), update.excludedIpRanges(), update.respectDnt(),
                update.locationPrecision() == null ? null
                        : LocationPrecision.fromApiName(update.locationPrecision().getValue()))));
    }

    private static SitePrivacy privacy(final StoredPrivacy privacy) {
        return new SitePrivacy(privacy.paths(), privacy.ranges(), privacy.respectDnt(),
                com.openmetrics.api.model.LocationPrecision.fromValue(privacy.locationPrecision().apiName()));
    }

    @Override
    public ResponseEntity<Site> getSite(final UUID siteId) {
        return ResponseEntity.ok(site(sites.get(userProfiles.current().id(), siteId)));
    }

    @Override
    public ResponseEntity<Site> updateSite(final UUID siteId, final SiteUpdate siteUpdate,
            final @Nullable String idempotencyKey) {
        return ResponseEntity.ok(site(sites.update(userProfiles.current().id(), siteId, siteUpdate.name(),
                siteUpdate.timezone(),
                siteUpdate.reportingCurrency() == null ? null : siteUpdate.reportingCurrency().getValue(),
                siteUpdate.personalDataGuard() == null ? null : siteUpdate.personalDataGuard().getValue(),
                siteUpdate.retentionMonths() == null ? null : siteUpdate.retentionMonths().getValue())));
    }

    @Override
    public ResponseEntity<DeletionRequest> deleteSite(final UUID siteId, final @Nullable String idempotencyKey) {
        final com.openmetrics.privacy.DeletionRequest request =
                sites.requestDeletion(userProfiles.current().id(), siteId);
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .location(URI.create("/api/v1/deletion-requests/" + request.id()))
                .body(request.toApi());
    }

    private static Site site(final StoredSite site) {
        return new Site(site.id(), site.organizationId(), site.name(), site.timezone(),
                ReportingCurrency.fromValue(site.reportingCurrency()),
                PersonalDataGuard.fromValue(site.personalDataGuard()), RetentionMonths.fromValue(site.retentionMonths()),
                site.hostnames(), site.environments(),
                site.createdAt().atOffset(ZoneOffset.UTC), site.updatedAt().atOffset(ZoneOffset.UTC));
    }
}
