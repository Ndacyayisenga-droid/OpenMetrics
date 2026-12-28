package com.openmetrics.support;

import com.openmetrics.FieldError;
import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.ValidationFailedException;
import com.openmetrics.audit.Actor;
import com.openmetrics.audit.AuditLog;
import com.openmetrics.audit.Target;
import com.openmetrics.notifications.Notice;
import com.openmetrics.notifications.NotificationKind;
import com.openmetrics.notifications.Notifications;
import com.openmetrics.organizations.Authorization;
import com.openmetrics.organizations.OrganizationRole;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Abuse suspensions (feature C9): staff stop the event collection of a site, or of every site of an organization,
 * with an internal reason and a notice to the owners, and lift it again. Ingest refuses the events of a suspended
 * site ({@code 403 ingest_suspended}) through the tracking-key lookup, so a change takes effect within that lookup's
 * cache lifetime (a minute). Both changes are staff records in the organization's audit log, and the owners are
 * notified in the app and by email; signing in, reading, exporting and deleting data keep working.
 */
@Service
@OnlyInRoles(Role.APP)
public class Suspensions {

    /** The page where owners see the suspensions. */
    static final String LINK = "/settings?tab=general";

    /** How many suspensions a list holds. */
    static final int LISTED = 50;

    private static final Logger LOG = LoggerFactory.getLogger(Suspensions.class);

    private final SupportRepository repository;

    private final Authorization authorization;

    private final AuditLog audit;

    private final Notifications notifications;

    private final TransactionTemplate transactions;

    private final Clock clock;

    Suspensions(final SupportRepository repository, final Authorization authorization, final AuditLog audit,
            final Notifications notifications, final PlatformTransactionManager transactionManager, final Clock clock) {
        this.repository = Objects.requireNonNull(repository, "repository must not be null");
        this.authorization = Objects.requireNonNull(authorization, "authorization must not be null");
        this.audit = Objects.requireNonNull(audit, "audit must not be null");
        this.notifications = Objects.requireNonNull(notifications, "notifications must not be null");
        this.transactions = new TransactionTemplate(
                Objects.requireNonNull(transactionManager, "transactionManager must not be null"));
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * Lists an organization's suspensions for a member: those in force first, then the newest.
     *
     * @param userId the member
     * @param organizationId the organization
     * @return at most 50 suspensions
     * @throws RuntimeException mapped to {@code 404} if the user is not a member
     */
    public List<Suspension> listForMember(final UUID userId, final UUID organizationId) {
        authorization.authorize(userId, organizationId, OrganizationRole::canReadSite);
        return repository.suspensions(organizationId, LISTED);
    }

    /**
     * Lists an organization's suspensions for staff.
     *
     * @param organizationId the organization
     * @return at most 50 suspensions, those in force first
     */
    public List<Suspension> list(final UUID organizationId) {
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        return repository.suspensions(organizationId, LISTED);
    }

    /**
     * Suspends the event collection of a site or of every site of an organization, and notifies the owners.
     *
     * @param organizationId the organization
     * @param siteId an active site of the organization, or null for every site
     * @param reason why, for staff only
     * @param notice what the owners are told
     * @param abuseFlagId an abuse flag of the organization it acts on, or null
     * @param staff the staff member
     * @return the suspension
     * @throws ValidationFailedException if the site or the flag is not the organization's
     * @throws SuspensionConflictException if the same scope is already suspended
     */
    public Suspension suspend(final UUID organizationId, final @Nullable UUID siteId, final String reason,
            final String notice, final @Nullable UUID abuseFlagId, final StaffMember staff) {
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        Objects.requireNonNull(reason, "reason must not be null");
        Objects.requireNonNull(notice, "notice must not be null");
        Objects.requireNonNull(staff, "staff must not be null");
        if (siteId != null && !repository.siteInOrganization(organizationId, siteId)) {
            throw new ValidationFailedException(new FieldError("/site_id", "not_found",
                    "Not an active site of this organization."));
        }
        if (abuseFlagId != null && !repository.flagInOrganization(organizationId, abuseFlagId)) {
            throw new ValidationFailedException(new FieldError("/abuse_flag_id", "not_found",
                    "Not an abuse flag of this organization."));
        }
        final Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        final Suspension suspension;
        try {
            suspension = Objects.requireNonNull(transactions.execute(status -> {
                final UUID id = repository.insertSuspension(organizationId, siteId, reason, notice, abuseFlagId,
                        staff.label(), now);
                audit.record(Actor.staff(staff.id()), "suspension.started", target(organizationId, siteId),
                        Map.of("suspension_id", id.toString()));
                return repository.suspension(id).orElseThrow();
            }));
        } catch (final DuplicateKeyException exception) {
            throw new SuspensionConflictException(siteId == null
                    ? "The organization is already suspended."
                    : "The site is already suspended.");
        }
        // The text is the staff member's own, in the language they wrote it in; the title is translated.
        notifyOwners(Notice.localized(NotificationKind.SUSPENSION, organizationId, LINK,
                "suspension:" + suspension.id(), language -> Notice.Content.of(siteId == null
                        ? language.text("Event collection of your organization is suspended",
                                "Die Erfassung von Ereignissen Ihrer Organisation ist ausgesetzt")
                        : language.text("Event collection of a website is suspended",
                                "Die Erfassung von Ereignissen einer Website ist ausgesetzt"), notice)));
        return suspension;
    }

    /**
     * Lifts a suspension, and notifies the owners that collection resumed.
     *
     * @param suspensionId the suspension
     * @param reason why
     * @param staff the staff member
     * @return the suspension, lifted
     * @throws SupportNotFoundException if there is no such suspension
     * @throws SuspensionConflictException if it was already lifted
     */
    public Suspension lift(final UUID suspensionId, final String reason, final StaffMember staff) {
        Objects.requireNonNull(suspensionId, "suspensionId must not be null");
        Objects.requireNonNull(reason, "reason must not be null");
        Objects.requireNonNull(staff, "staff must not be null");
        final Suspension lifted = Objects.requireNonNull(transactions.execute(status -> {
            final Suspension suspension = repository.suspension(suspensionId)
                    .orElseThrow(() -> new SupportNotFoundException("No suspension with this ID."));
            if (!repository.liftSuspension(suspensionId, staff.label(), reason, clock.instant())) {
                throw new SuspensionConflictException("The suspension was already lifted.");
            }
            audit.record(Actor.staff(staff.id()), "suspension.lifted",
                    target(suspension.organizationId(), suspension.siteId()),
                    Map.of("suspension_id", suspensionId.toString()));
            return repository.suspension(suspensionId).orElseThrow();
        }));
        notifyOwners(Notice.localized(NotificationKind.SUSPENSION, lifted.organizationId(), LINK,
                "suspension-lifted:" + lifted.id(), language -> Notice.Content.of(lifted.siteId() == null
                        ? language.text("Event collection of your organization resumed",
                                "Die Erfassung von Ereignissen Ihrer Organisation läuft wieder")
                        : language.text("Event collection of a website resumed",
                                "Die Erfassung von Ereignissen einer Website läuft wieder"),
                        language.text("The suspension was lifted. New events are collected again.",
                                "Die Aussetzung wurde aufgehoben. Neue Ereignisse werden wieder erfasst."))));
        return lifted;
    }

    private static Target target(final UUID organizationId, final @Nullable UUID siteId) {
        return siteId == null ? Target.of(organizationId, "organization", organizationId)
                : Target.of(organizationId, "site", siteId);
    }

    /** Notifies the owners; the change stands also when that fails, so a failure is only logged. */
    private void notifyOwners(final Notice notice) {
        try {
            notifications.sendToOwners(notice);
        } catch (final RuntimeException exception) {
            LOG.warn("The owners could not be notified of a suspension change", exception);
        }
    }

    /**
     * The staff member acting, as the Admin API knows them.
     *
     * @param id their stable ID in the audit log
     * @param label their email, or subject when they have none
     */
    public record StaffMember(UUID id, String label) {

        /** Checks that no value is null. */
        public StaffMember {
            Objects.requireNonNull(id, "id must not be null");
            Objects.requireNonNull(label, "label must not be null");
        }
    }
}
