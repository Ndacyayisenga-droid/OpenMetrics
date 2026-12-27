package com.openmetrics.sites;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.sites.SiteRepository.StoredSite;
import com.openmetrics.sites.trackingkeys.LocationPrecision;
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
        return new ReadableSite(site.organizationId(), site.id(), site.timezone(), site.reportingCurrency(),
                site.retentionMonths(), LocationPrecision.fromApiName(site.locationPrecision()));
    }

    /**
     * Returns the site if it is an active site of the organization: for callers that act for a whole organization,
     * such as a secret API key with the {@code stats:read} scope.
     *
     * @param organizationId the caller's organization
     * @param siteId the site
     * @return the site
     * @throws RuntimeException mapped to {@code 404 not_found} if the site does not exist, is being deleted or
     *         belongs to another organization
     */
    public ReadableSite readableInOrganization(final UUID organizationId, final UUID siteId) {
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        Objects.requireNonNull(siteId, "siteId must not be null");
        final StoredSite site = sites.getInOrganization(organizationId, siteId);
        return new ReadableSite(site.organizationId(), site.id(), site.timezone(), site.reportingCurrency(),
                site.retentionMonths(), LocationPrecision.fromApiName(site.locationPrecision()));
    }

    /**
     * Returns whether a site the user may read has an environment.
     *
     * @param site the site, from {@link #readable}
     * @param environment the environment's name
     * @return {@code true} if the site has it
     */
    public boolean hasEnvironment(final ReadableSite site, final String environment) {
        Objects.requireNonNull(site, "site must not be null");
        Objects.requireNonNull(environment, "environment must not be null");
        return sites.hasEnvironment(site.siteId(), environment);
    }

    /**
     * Returns whether the user may change the analysis of a site they can read: its goals, funnels and report
     * schedules, and what other members saved for it (reports, segments, annotations).
     *
     * @param userId the user
     * @param siteId the site
     * @return {@code true} for owners, admins and editors of the site's organization
     * @throws RuntimeException mapped to {@code 404 not_found} if the user may not read the site
     */
    public boolean editable(final UUID userId, final UUID siteId) {
        Objects.requireNonNull(userId, "userId must not be null");
        Objects.requireNonNull(siteId, "siteId must not be null");
        return sites.canEditAnalysis(userId, siteId);
    }

    /**
     * Returns whether the user may manage a site they can read: change its settings, keys, sharing and event
     * schemas.
     *
     * @param userId the user
     * @param siteId the site
     * @return {@code true} for owners and admins of the site's organization
     * @throws RuntimeException mapped to {@code 404 not_found} if the user may not read the site
     */
    public boolean manageable(final UUID userId, final UUID siteId) {
        Objects.requireNonNull(userId, "userId must not be null");
        Objects.requireNonNull(siteId, "siteId must not be null");
        return sites.canManage(userId, siteId);
    }

    /**
     * A site the user may read.
     *
     * @param organizationId the site's organization
     * @param siteId the site
     * @param timezone the site's IANA timezone
     * @param reportingCurrency the ISO 4217 code the site's revenue is reported in
     * @param retentionMonths how many months of the site's data are kept; queries never read older data
     * @param locationPrecision how precisely the site stores visitors' locations, so which location dimensions it
     *     collects
     */
    public record ReadableSite(UUID organizationId, UUID siteId, String timezone, String reportingCurrency,
            int retentionMonths, LocationPrecision locationPrecision) {

        /** How many months of data a site keeps unless its owner chooses fewer; also the most it keeps. */
        public static final int DEFAULT_RETENTION_MONTHS = 24;

        /** Checks that no value is null and that the retention period is between 1 and 24 months. */
        public ReadableSite {
            Objects.requireNonNull(organizationId, "organizationId must not be null");
            Objects.requireNonNull(siteId, "siteId must not be null");
            Objects.requireNonNull(timezone, "timezone must not be null");
            Objects.requireNonNull(reportingCurrency, "reportingCurrency must not be null");
            Objects.requireNonNull(locationPrecision, "locationPrecision must not be null");
            if (retentionMonths < 1 || retentionMonths > DEFAULT_RETENTION_MONTHS) {
                throw new IllegalArgumentException("retentionMonths must be between 1 and 24");
            }
        }

        /**
         * Creates a site with the default retention period of 24 months.
         *
         * @param organizationId the site's organization
         * @param siteId the site
         * @param timezone the site's IANA timezone
         * @param reportingCurrency the ISO 4217 code the site's revenue is reported in
         */
        public ReadableSite(final UUID organizationId, final UUID siteId, final String timezone,
                final String reportingCurrency) {
            this(organizationId, siteId, timezone, reportingCurrency, DEFAULT_RETENTION_MONTHS);
        }

        /**
         * Creates a site that stores locations down to the city.
         *
         * @param organizationId the site's organization
         * @param siteId the site
         * @param timezone the site's IANA timezone
         * @param reportingCurrency the ISO 4217 code the site's revenue is reported in
         * @param retentionMonths how many months of the site's data are kept
         */
        public ReadableSite(final UUID organizationId, final UUID siteId, final String timezone,
                final String reportingCurrency, final int retentionMonths) {
            this(organizationId, siteId, timezone, reportingCurrency, retentionMonths, LocationPrecision.CITY);
        }
    }
}
