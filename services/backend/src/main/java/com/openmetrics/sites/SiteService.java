package com.openmetrics.sites;

import com.openmetrics.AddressRange;
import com.openmetrics.FieldError;
import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.ValidationFailedException;
import com.openmetrics.audit.Actor;
import com.openmetrics.audit.AuditLog;
import com.openmetrics.audit.Target;
import com.openmetrics.organizations.Authorization;
import com.openmetrics.organizations.Membership;
import com.openmetrics.organizations.OrganizationNotFoundException;
import com.openmetrics.organizations.OrganizationRole;
import com.openmetrics.privacy.DeletionRequest;
import com.openmetrics.privacy.DeletionRequests;
import com.openmetrics.sites.SiteRepository.StoredEnvironment;
import com.openmetrics.sites.SiteRepository.StoredPrivacy;
import com.openmetrics.sites.trackingkeys.LocationPrecision;
import com.openmetrics.sites.SiteRepository.StoredHostname;
import com.openmetrics.sites.SiteRepository.StoredSite;
import com.openmetrics.sites.SiteRepository.StoredTrackingKey;
import com.openmetrics.sites.trackingkeys.PathPattern;
import com.openmetrics.sites.trackingkeys.ValidationMode;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Predicate;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Manages sites and their hostnames for the API (contracts/openapi.yaml, tags Sites and Hostnames). Every method
 * first authorizes the user through the Organizations module, and takes the organization ID for its queries from
 * the authorization result (docs/ARCHITECTURE.md, section 5.5). Only in the app role: the Organizations module
 * runs only there.
 */
@Service
@OnlyInRoles(Role.APP)
class SiteService {

    /** A site has at most this many hostnames (contracts/openapi.yaml, {@code Site.hostnames}). */
    static final int MAX_HOSTNAMES = 20;

    /** The most environments of one site, {@code production} included (contracts/openapi.yaml). */
    static final int MAX_ENVIRONMENTS = 10;

    private static final String SITE_NOT_FOUND = "No site with this ID.";

    private final SiteRepository sites;

    private final Authorization authorization;

    private final AuditLog auditLog;

    private final DeletionRequests deletionRequests;

    SiteService(final SiteRepository sites, final Authorization authorization, final AuditLog auditLog,
            final DeletionRequests deletionRequests) {
        this.sites = Objects.requireNonNull(sites, "sites must not be null");
        this.authorization = Objects.requireNonNull(authorization, "authorization must not be null");
        this.auditLog = Objects.requireNonNull(auditLog, "auditLog must not be null");
        this.deletionRequests = Objects.requireNonNull(deletionRequests, "deletionRequests must not be null");
    }

    List<StoredSite> list(final UUID userId, final UUID organizationId, final @Nullable UUID afterId, final int limit) {
        final Membership membership = authorization.authorize(userId, organizationId, OrganizationRole::canReadSite);
        return sites.list(membership.organizationId(), afterId, limit);
    }

    @Transactional
    StoredSite create(final UUID userId, final UUID organizationId, final String name, final String timezone,
            final String reportingCurrency, final List<String> hostnames) {
        final Membership membership = authorization.authorize(userId, organizationId, OrganizationRole::canManageSite);
        final String validName = validName(name);
        validTimezone(timezone);
        final List<String> validHostnames = validHostnames(hostnames);
        requireUnused(membership.organizationId(), validHostnames);
        final UUID siteId;
        try {
            siteId = sites.create(membership.organizationId(), validName, timezone, reportingCurrency, validHostnames,
                    TrackingKeys.newKey());
        } catch (final DuplicateKeyException exception) {
            throw inUse(validHostnames);
        }
        auditLog.record(Actor.user(userId), "site.created",
                Target.of(membership.organizationId(), "site", siteId), Map.of("timezone", timezone));
        return sites.find(membership.organizationId(), siteId).orElseThrow();
    }

    StoredSite get(final UUID userId, final UUID siteId) {
        final Membership membership = authorize(userId, siteId, OrganizationRole::canReadSite);
        return sites.find(membership.organizationId(), siteId).orElseThrow(() -> new SiteNotFoundException(SITE_NOT_FOUND));
    }

    /**
     * Returns an active site of the organization, for a caller that acts for the whole organization (a secret API
     * key); a site of another organization is {@code 404}, like one that does not exist.
     */
    StoredSite getInOrganization(final UUID organizationId, final UUID siteId) {
        return sites.find(organizationId, siteId).orElseThrow(() -> new SiteNotFoundException(SITE_NOT_FOUND));
    }

    /** Whether the user may manage the site; a site the user may not read is {@code 404}. */
    boolean canManage(final UUID userId, final UUID siteId) {
        return authorize(userId, siteId, OrganizationRole::canReadSite).role().canManageSite();
    }

    /** Whether the user may change the site's analysis; a site the user may not read is {@code 404}. */
    boolean canEditAnalysis(final UUID userId, final UUID siteId) {
        return authorize(userId, siteId, OrganizationRole::canReadSite).role().canEditAnalysis();
    }

    /**
     * Changes the name, timezone, reporting currency, personal-data guard and retention sent. A changed timezone
     * applies from now on (section 6.3) and is recorded in the audit log with the time it took effect; so are a
     * changed reporting currency, which applies to every report, a changed personal-data guard, which ingest applies
     * within its key cache's lifetime, and a changed retention period, which the stats queries apply at once and the
     * daily retention job enforces (section 9.1).
     */
    @Transactional
    StoredSite update(final UUID userId, final UUID siteId, final @Nullable String name,
            final @Nullable String timezone, final @Nullable String reportingCurrency,
            final @Nullable String personalDataGuard, final @Nullable Integer retentionMonths) {
        if (name == null && timezone == null && reportingCurrency == null && personalDataGuard == null
                && retentionMonths == null) {
            throw new ValidationFailedException(new FieldError("", "required",
                    "Send at least one of name, timezone, reporting_currency, personal_data_guard and "
                            + "retention_months."));
        }
        final Membership membership = authorize(userId, siteId, OrganizationRole::canManageSite);
        final String newName = name == null ? null : validName(name);
        if (timezone != null) {
            validTimezone(timezone);
        }
        final StoredSite current = locked(membership, siteId);
        final String newTimezone = timezone == null ? current.timezone() : timezone;
        final String newCurrency = reportingCurrency == null ? current.reportingCurrency() : reportingCurrency;
        final String newGuard = personalDataGuard == null ? current.personalDataGuard() : personalDataGuard;
        final int newRetention = retentionMonths == null ? current.retentionMonths() : retentionMonths;
        final Instant effectiveAt = sites.update(siteId, newName == null ? current.name() : newName, newTimezone,
                newCurrency, newGuard, newRetention);
        if (!newTimezone.equals(current.timezone())) {
            auditLog.record(Actor.user(userId), "site.timezone_changed",
                    Target.of(membership.organizationId(), "site", siteId),
                    Map.of("from", current.timezone(), "to", newTimezone, "effective_at", effectiveAt.toString()));
        }
        if (!newCurrency.equals(current.reportingCurrency())) {
            auditLog.record(Actor.user(userId), "site.reporting_currency_changed",
                    Target.of(membership.organizationId(), "site", siteId),
                    Map.of("from", current.reportingCurrency(), "to", newCurrency));
        }
        if (!newGuard.equals(current.personalDataGuard())) {
            auditLog.record(Actor.user(userId), "site.personal_data_guard_changed",
                    Target.of(membership.organizationId(), "site", siteId),
                    Map.of("from", current.personalDataGuard(), "to", newGuard));
        }
        if (newRetention != current.retentionMonths()) {
            auditLog.record(Actor.user(userId), "site.retention_changed",
                    Target.of(membership.organizationId(), "site", siteId),
                    Map.of("from_months", String.valueOf(current.retentionMonths()),
                            "to_months", String.valueOf(newRetention), "effective_at", effectiveAt.toString()));
        }
        return sites.find(membership.organizationId(), siteId).orElseThrow();
    }

    /**
     * Returns a site's privacy settings (features T10 and T11).
     *
     * @param userId the user
     * @param siteId the site; one the user may not read is {@code 404}
     * @return the path patterns and IP ranges as stored, whether the site honours Do-Not-Track, and its location
     *     precision
     */
    StoredPrivacy privacy(final UUID userId, final UUID siteId) {
        authorize(userId, siteId, OrganizationRole::canReadSite);
        return sites.privacy(siteId);
    }

    /**
     * Replaces the settings sent. Patterns are checked ({@link PathPattern}), ranges checked and stored in canonical
     * notation ({@link AddressRange#cidr()}), duplicates dropped. Ingest applies the change within its key cache's
     * lifetime. The audit log records how many patterns and ranges there are, never the ranges themselves, and
     * whether the site honours Do-Not-Track and its location precision, each only when it changed.
     */
    @Transactional
    StoredPrivacy updatePrivacy(final UUID userId, final UUID siteId, final @Nullable List<String> paths,
            final @Nullable List<String> ranges, final @Nullable Boolean respectDnt,
            final @Nullable LocationPrecision locationPrecision) {
        if (paths == null && ranges == null && respectDnt == null && locationPrecision == null) {
            throw new ValidationFailedException(new FieldError("", "required",
                    "Send at least one of excluded_paths, excluded_ip_ranges, respect_dnt and location_precision."));
        }
        final Membership membership = authorize(userId, siteId, OrganizationRole::canManageSite);
        final List<FieldError> errors = new ArrayList<>();
        final List<String> newPaths = paths == null ? null : validPaths(paths, errors);
        final List<String> newRanges = ranges == null ? null : validRanges(ranges, errors);
        if (!errors.isEmpty()) {
            throw new ValidationFailedException(errors.toArray(FieldError[]::new));
        }
        locked(membership, siteId);
        final StoredPrivacy current = sites.privacy(siteId);
        final StoredPrivacy updated = new StoredPrivacy(newPaths == null ? current.paths() : newPaths,
                newRanges == null ? current.ranges() : newRanges,
                respectDnt == null ? current.respectDnt() : respectDnt,
                locationPrecision == null ? current.locationPrecision() : locationPrecision);
        if (!updated.equals(current)) {
            sites.updatePrivacy(siteId, updated);
            final Target target = Target.of(membership.organizationId(), "site", siteId);
            if (!updated.paths().equals(current.paths()) || !updated.ranges().equals(current.ranges())) {
                auditLog.record(Actor.user(userId), "site.exclusions_changed", target,
                        Map.of("paths", String.valueOf(updated.paths().size()),
                                "ip_ranges", String.valueOf(updated.ranges().size())));
            }
            if (updated.respectDnt() != current.respectDnt()) {
                auditLog.record(Actor.user(userId), "site.respect_dnt_changed", target,
                        Map.of("respect_dnt", String.valueOf(updated.respectDnt())));
            }
            if (updated.locationPrecision() != current.locationPrecision()) {
                auditLog.record(Actor.user(userId), "site.location_precision_changed", target,
                        Map.of("location_precision", updated.locationPrecision().apiName()));
            }
        }
        return updated;
    }

    private static List<String> validPaths(final List<String> paths, final List<FieldError> errors) {
        final List<String> valid = new ArrayList<>();
        for (int i = 0; i < paths.size(); i++) {
            try {
                final String text = new PathPattern(paths.get(i)).text();
                if (!valid.contains(text)) {
                    valid.add(text);
                }
            } catch (final IllegalArgumentException exception) {
                errors.add(new FieldError("/excluded_paths/" + i, FieldError.INVALID_FORMAT,
                        exception.getMessage() + "."));
            }
        }
        return valid;
    }

    private static List<String> validRanges(final List<String> ranges, final List<FieldError> errors) {
        final List<String> valid = new ArrayList<>();
        for (int i = 0; i < ranges.size(); i++) {
            try {
                final String cidr = AddressRange.parse(ranges.get(i)).cidr();
                if (!valid.contains(cidr)) {
                    valid.add(cidr);
                }
            } catch (final IllegalArgumentException exception) {
                errors.add(new FieldError("/excluded_ip_ranges/" + i, FieldError.INVALID_FORMAT,
                        "Must be an IP address or a CIDR range, for example 203.0.113.0/24 or 2001:db8::/32."));
            }
        }
        return valid;
    }

    /** Hides the site, frees its hostnames, disables its keys and records a deletion request (section 9.2). */
    @Transactional
    DeletionRequest requestDeletion(final UUID userId, final UUID siteId) {
        final Membership membership = authorize(userId, siteId, OrganizationRole::canManageOrganization);
        locked(membership, siteId);
        return deletionRequests.requestSiteDeletion(userId, membership.organizationId(), siteId);
    }

    List<StoredHostname> hostnames(final UUID userId, final UUID siteId) {
        final Membership membership = authorize(userId, siteId, OrganizationRole::canReadSite);
        sites.find(membership.organizationId(), siteId).orElseThrow(() -> new SiteNotFoundException(SITE_NOT_FOUND));
        return sites.hostnames(siteId);
    }

    @Transactional
    StoredHostname addHostname(final UUID userId, final UUID siteId, final String hostname) {
        final Membership membership = authorize(userId, siteId, OrganizationRole::canManageSite);
        final StoredSite site = locked(membership, siteId);
        final String validHostname = hostname.toLowerCase(Locale.ROOT);
        requireUnused(membership.organizationId(), List.of(validHostname));
        if (site.hostnames().size() >= MAX_HOSTNAMES) {
            throw new SiteConflictException("A site can have at most " + MAX_HOSTNAMES + " hostnames.");
        }
        try {
            return sites.addHostname(membership.organizationId(), siteId, validHostname);
        } catch (final DuplicateKeyException exception) {
            throw inUse(List.of(validHostname));
        }
    }

    @Transactional
    void removeHostname(final UUID userId, final UUID siteId, final String hostname) {
        final Membership membership = authorize(userId, siteId, OrganizationRole::canManageSite);
        final StoredSite site = locked(membership, siteId);
        final String validHostname = hostname.toLowerCase(Locale.ROOT);
        if (!site.hostnames().contains(validHostname)) {
            throw new SiteNotFoundException("The site does not allow this hostname.");
        }
        if (site.hostnames().size() == 1) {
            throw new SiteConflictException("A site needs at least one hostname.");
        }
        sites.removeHostname(siteId, validHostname);
    }

    List<StoredTrackingKey> trackingKeys(final UUID userId, final UUID siteId) {
        final Membership membership = authorize(userId, siteId, OrganizationRole::canReadSite);
        sites.find(membership.organizationId(), siteId).orElseThrow(() -> new SiteNotFoundException(SITE_NOT_FOUND));
        return sites.trackingKeys(siteId);
    }

    /**
     * Adds an environment with its own tracking key. Recorded in the audit log (without the key).
     *
     * @throws SiteConflictException if the site already has the environment, or {@value #MAX_ENVIRONMENTS}
     */
    @Transactional
    StoredTrackingKey addEnvironment(final UUID userId, final UUID siteId, final String name) {
        final Membership membership = authorize(userId, siteId, OrganizationRole::canManageSite);
        locked(membership, siteId);
        final List<String> environments = sites.environments(siteId);
        if (environments.contains(name)) {
            throw new SiteConflictException("The site already has an environment named " + name + ".");
        }
        if (deletionRequests.environmentBeingDeleted(siteId, name)) {
            throw new SiteConflictException("The data of the deleted environment " + name
                    + " is still being deleted. Try again in a few minutes.");
        }
        if (environments.size() >= MAX_ENVIRONMENTS) {
            throw new SiteConflictException("A site can have at most " + MAX_ENVIRONMENTS + " environments.");
        }
        final StoredTrackingKey added;
        try {
            added = sites.addEnvironment(siteId, name, TrackingKeys.newKey());
        } catch (final DuplicateKeyException exception) {
            throw new SiteConflictException("The site already has an environment named " + name + ".");
        }
        auditLog.record(Actor.user(userId), "environment.created", Target.of(membership.organizationId(), "site", siteId),
                Map.of("environment", name));
        return added;
    }

    /**
     * Deletes an environment with its tracking keys at once, and requests the deletion of its events (section 9.2):
     * they are hidden within minutes and deleted from live systems within 7 days. Production cannot be deleted.
     * Recorded in the audit log.
     *
     * @throws SiteNotFoundException if the user may not see the site, or it has no environment with this name
     * @throws SiteConflictException for the production environment
     */
    @Transactional
    DeletionRequest deleteEnvironment(final UUID userId, final UUID siteId, final String name) {
        final Membership membership = authorize(userId, siteId, OrganizationRole::canManageSite);
        locked(membership, siteId);
        if (SiteRepository.PRODUCTION.equals(name)) {
            throw new SiteConflictException("The production environment cannot be deleted. Delete the site instead.");
        }
        if (!sites.deleteEnvironment(siteId, name)) {
            throw new SiteNotFoundException("The site has no environment with this name.");
        }
        auditLog.record(Actor.user(userId), "environment.deleted", Target.of(membership.organizationId(), "site", siteId),
                Map.of("environment", name));
        return deletionRequests.requestEnvironmentDeletion(userId, membership.organizationId(), siteId, name);
    }

    /**
     * Returns a site's environments with their validation modes.
     *
     * @throws SiteNotFoundException if the user may not see the site
     */
    List<StoredEnvironment> environments(final UUID userId, final UUID siteId) {
        final Membership membership = authorize(userId, siteId, OrganizationRole::canReadSite);
        sites.find(membership.organizationId(), siteId).orElseThrow(() -> new SiteNotFoundException(SITE_NOT_FOUND));
        return sites.environmentDetails(siteId);
    }

    /**
     * Sets how an environment's events are checked against the site's event schemas. Recorded in the audit log.
     *
     * @throws SiteNotFoundException if the user may not see the site, or it has no environment with this name
     */
    @Transactional
    StoredEnvironment updateEnvironment(final UUID userId, final UUID siteId, final String name,
            final ValidationMode mode) {
        final Membership membership = authorize(userId, siteId, OrganizationRole::canManageSite);
        locked(membership, siteId);
        final StoredEnvironment updated = sites.setValidationMode(siteId, name, mode)
                .orElseThrow(() -> new SiteNotFoundException("The site has no environment with this name."));
        auditLog.record(Actor.user(userId), "environment.updated", Target.of(membership.organizationId(), "site", siteId),
                Map.of("environment", name, "validation_mode", mode.apiName()));
        return updated;
    }

    /**
     * Returns whether a site has an environment, for reading its data. The caller has authorized the user.
     *
     * @param siteId the site
     * @param name the environment's name
     * @return {@code true} if the site has it
     */
    boolean hasEnvironment(final UUID siteId, final String name) {
        return sites.environments(siteId).contains(name);
    }

    /**
     * Issues a new tracking key for an environment; the previous key keeps working for the grace period. Recorded in
     * the audit log (without the keys).
     */
    @Transactional
    StoredTrackingKey rotateTrackingKey(final UUID userId, final UUID siteId, final String environment,
            final int graceHours) {
        final Membership membership = authorize(userId, siteId, OrganizationRole::canManageSite);
        locked(membership, siteId);
        final StoredTrackingKey rotated = sites.rotateTrackingKey(siteId, environment, TrackingKeys.newKey(), graceHours)
                .orElseThrow(() -> new SiteNotFoundException("The site has no environment with this name."));
        auditLog.record(Actor.user(userId), "tracking_key.rotated",
                Target.of(membership.organizationId(), "site", siteId),
                Map.of("environment", environment, "previous_key_grace_hours", Integer.toString(graceHours)));
        return rotated;
    }

    /** Authorizes the user for the site's organization; a site the user may not see does not exist for them. */
    private Membership authorize(final UUID userId, final UUID siteId, final Predicate<OrganizationRole> decision) {
        final UUID organizationId = sites.findOrganization(siteId)
                .orElseThrow(() -> new SiteNotFoundException(SITE_NOT_FOUND));
        try {
            return authorization.authorize(userId, organizationId, decision);
        } catch (final OrganizationNotFoundException exception) {
            throw new SiteNotFoundException(SITE_NOT_FOUND);
        }
    }

    /** Locks the site for the rest of the transaction; it may have been deleted since it was authorized. */
    private StoredSite locked(final Membership membership, final UUID siteId) {
        if (!sites.lock(membership.organizationId(), siteId)) {
            throw new SiteNotFoundException(SITE_NOT_FOUND);
        }
        return sites.find(membership.organizationId(), siteId).orElseThrow();
    }

    private void requireUnused(final UUID organizationId, final List<String> hostnames) {
        final List<String> inUse = sites.hostnamesInUse(organizationId, hostnames);
        if (!inUse.isEmpty()) {
            throw inUse(inUse);
        }
    }

    private static SiteConflictException inUse(final List<String> hostnames) {
        return new SiteConflictException(String.join(", ", hostnames)
                + (hostnames.size() == 1 ? " is" : " are") + " already allowed for a site of this organization.");
    }

    private static String validName(final String name) {
        final String stripped = name.strip();
        if (stripped.isEmpty()) {
            throw new ValidationFailedException(
                    new FieldError("/name", FieldError.INVALID_FORMAT, "Must not be blank."));
        }
        return stripped;
    }

    /** The contract's pattern only checks the form; the name must also be in the timezone database. */
    private static void validTimezone(final String timezone) {
        if (!ZoneId.getAvailableZoneIds().contains(timezone)) {
            throw new ValidationFailedException(new FieldError("/timezone", FieldError.INVALID_FORMAT,
                    "Must be an IANA timezone name, for example Europe/Berlin."));
        }
    }

    /** Lowercases the hostnames (the contract matches them case-insensitively) and refuses duplicates. */
    private static List<String> validHostnames(final List<String> hostnames) {
        final List<String> lowercase = new ArrayList<>();
        final List<FieldError> errors = new ArrayList<>();
        for (int i = 0; i < hostnames.size(); i++) {
            final String hostname = hostnames.get(i).toLowerCase(Locale.ROOT);
            if (lowercase.contains(hostname)) {
                errors.add(new FieldError("/hostnames/" + i, FieldError.INVALID_FORMAT, "Is listed more than once."));
            }
            lowercase.add(hostname);
        }
        if (!errors.isEmpty()) {
            throw new ValidationFailedException(errors.toArray(FieldError[]::new));
        }
        return lowercase.stream().sorted().toList();
    }
}
