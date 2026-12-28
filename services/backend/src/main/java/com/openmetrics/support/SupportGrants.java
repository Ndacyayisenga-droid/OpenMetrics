package com.openmetrics.support;

import com.openmetrics.FieldError;
import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.ValidationFailedException;
import com.openmetrics.audit.Actor;
import com.openmetrics.audit.AuditLog;
import com.openmetrics.audit.Target;
import com.openmetrics.organizations.Authorization;
import com.openmetrics.organizations.OrganizationRole;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Support access grants (feature C9): owners let staff see the analytics of one site, or of every site of the
 * organization, read-only, for at most seven days, and can revoke that at any time. Staff read data only through a
 * grant in force ({@link #requireInForce}), and every view is a staff record in the organization's audit log
 * ({@link #recordView}), so owners and admins see who looked and when.
 */
@Service
@OnlyInRoles(Role.APP)
public class SupportGrants {

    /** The longest grant. */
    public static final Duration MAX_DURATION = Duration.ofDays(7);

    /** How far back the list of grants reaches, by the end of a grant. */
    static final Duration LISTED_FOR = Duration.ofDays(90);

    private final SupportRepository repository;

    private final Authorization authorization;

    private final AuditLog audit;

    private final Clock clock;

    SupportGrants(final SupportRepository repository, final Authorization authorization, final AuditLog audit,
            final Clock clock) {
        this.repository = Objects.requireNonNull(repository, "repository must not be null");
        this.authorization = Objects.requireNonNull(authorization, "authorization must not be null");
        this.audit = Objects.requireNonNull(audit, "audit must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * Lists the organization's grants that ended at most 90 days ago, or have not ended, newest first.
     *
     * @param userId the owner or admin asking
     * @param organizationId the organization
     * @return the grants
     * @throws RuntimeException mapped to {@code 404} or {@code 403} if the user may not read them
     */
    public List<SupportGrant> list(final UUID userId, final UUID organizationId) {
        authorization.authorize(userId, organizationId, OrganizationRole::canReadAuditLog);
        return repository.grants(organizationId, clock.instant().minus(LISTED_FOR));
    }

    /**
     * Grants staff access.
     *
     * @param userId the owner granting it
     * @param organizationId the organization
     * @param siteId a site of the organization, or null for every site
     * @param hours how long, 1 to 168
     * @param note why, or null
     * @return the grant
     * @throws RuntimeException mapped to {@code 404} or {@code 403} if the user is not an owner
     * @throws ValidationFailedException if the site is not an active site of the organization or the duration is out
     *     of range
     */
    @Transactional
    public SupportGrant grant(final UUID userId, final UUID organizationId, final @Nullable UUID siteId,
            final int hours, final @Nullable String note) {
        authorization.authorize(userId, organizationId, OrganizationRole::canManageOrganization);
        if (hours < 1 || hours > MAX_DURATION.toHours()) {
            throw new ValidationFailedException(new FieldError("/hours", "out_of_range",
                    "Must be between 1 and " + MAX_DURATION.toHours() + " hours."));
        }
        if (siteId != null && !repository.siteInOrganization(organizationId, siteId)) {
            throw new ValidationFailedException(new FieldError("/site_id", "not_found",
                    "Not a site of this organization."));
        }
        final String stripped = note == null ? null : note.strip();
        final Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        final UUID id = repository.insertGrant(organizationId, siteId,
                stripped == null || stripped.isEmpty() ? null : stripped, userId, now, now.plus(Duration.ofHours(hours)));
        final Map<String, String> details = new HashMap<>();
        details.put("hours", Integer.toString(hours));
        details.put("site_id", siteId == null ? "all" : siteId.toString());
        audit.record(Actor.user(userId), "support_access.granted", Target.of(organizationId, "support_grant", id),
                details);
        return repository.grant(organizationId, id).orElseThrow();
    }

    /**
     * Ends a grant at once; a grant that has already ended stays as it is.
     *
     * @param userId the owner revoking it
     * @param organizationId the organization
     * @param grantId the grant
     * @return the grant
     * @throws RuntimeException mapped to {@code 404} or {@code 403} if the user is not an owner
     * @throws SupportNotFoundException if the organization has no such grant
     */
    @Transactional
    public SupportGrant revoke(final UUID userId, final UUID organizationId, final UUID grantId) {
        authorization.authorize(userId, organizationId, OrganizationRole::canManageOrganization);
        repository.grant(organizationId, grantId)
                .orElseThrow(() -> new SupportNotFoundException("No support access grant with this ID."));
        if (repository.revokeGrant(grantId, userId, clock.instant())) {
            audit.record(Actor.user(userId), "support_access.revoked",
                    Target.of(organizationId, "support_grant", grantId), Map.of());
        }
        return repository.grant(organizationId, grantId).orElseThrow();
    }

    /**
     * Lists the organization's grants in force, for staff.
     *
     * @param organizationId the organization
     * @return the grants, newest first
     */
    public List<SupportGrant> inForce(final UUID organizationId) {
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        return repository.grantsInForce(organizationId, clock.instant());
    }

    /**
     * Returns a grant in force that covers a site of the organization, for staff about to read its data.
     *
     * @param organizationId the organization
     * @param siteId the site
     * @return the grant (the newest, when several cover the site)
     * @throws SupportAccessRequiredException if none does
     */
    public SupportGrant requireInForce(final UUID organizationId, final UUID siteId) {
        Objects.requireNonNull(siteId, "siteId must not be null");
        return inForce(organizationId).stream().filter(grant -> grant.covers(siteId)).findFirst()
                .orElseThrow(SupportAccessRequiredException::new);
    }

    /**
     * Records that a staff member viewed a site's data through a grant: a {@code support_access.viewed} record of
     * the staff member in the organization's audit log, about the grant.
     *
     * @param grant the grant in force, from {@link #requireInForce}
     * @param siteId the site
     * @param staffId the staff member's stable ID in the audit log
     * @param view what was viewed, for example {@code overview:30d}
     */
    @Transactional
    public void recordView(final SupportGrant grant, final UUID siteId, final UUID staffId, final String view) {
        Objects.requireNonNull(grant, "grant must not be null");
        Objects.requireNonNull(siteId, "siteId must not be null");
        Objects.requireNonNull(staffId, "staffId must not be null");
        Objects.requireNonNull(view, "view must not be null");
        audit.record(Actor.staff(staffId), SupportRepository.VIEWED,
                Target.of(grant.organizationId(), "support_grant", grant.id()),
                Map.of("site_id", siteId.toString(), "view", view));
    }
}
