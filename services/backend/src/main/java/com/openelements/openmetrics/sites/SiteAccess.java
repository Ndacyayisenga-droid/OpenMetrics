package com.openelements.openmetrics.sites;

import com.openelements.openmetrics.OnlyInRoles;
import com.openelements.openmetrics.Role;
import com.openelements.openmetrics.sites.SiteRepository.StoredSite;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Authorizes reading a site, for the modules that serve data of a site (stats, installation status). A site the
 * user may not read answers {@code 404 not_found}, like a site that does not exist.
 */
@Service
@OnlyInRoles(Role.APP)
public class SiteAccess {

    private final SiteService sites;

    SiteAccess(final SiteService sites) {
        this.sites = Objects.requireNonNull(sites, "sites must not be null");
    }

    /**
     * Returns the site if the user may read it.
     *
     * @param userId the user
     * @param siteId the site
     * @return the site
     * @throws RuntimeException mapped to {@code 404 not_found} if the site does not exist, is being deleted or
     *         belongs to an organization the user is not a member of
     */
    public ReadableSite readable(final UUID userId, final UUID siteId) {
        Objects.requireNonNull(userId, "userId must not be null");
        Objects.requireNonNull(siteId, "siteId must not be null");
        final StoredSite site = sites.get(userId, siteId);
        return new ReadableSite(site.organizationId(), site.id(), site.timezone());
    }

    /**
     * A site the user may read.
     *
     * @param organizationId the site's organization
     * @param siteId the site
     * @param timezone the site's IANA timezone
     */
    public record ReadableSite(UUID organizationId, UUID siteId, String timezone) {

        /** Checks that no value is null. */
        public ReadableSite {
            Objects.requireNonNull(organizationId, "organizationId must not be null");
            Objects.requireNonNull(siteId, "siteId must not be null");
            Objects.requireNonNull(timezone, "timezone must not be null");
        }
    }
}
