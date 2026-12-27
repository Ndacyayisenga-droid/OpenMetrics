package com.openmetrics.exports;

import com.openmetrics.FieldError;
import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.SchedulePeriods;
import com.openmetrics.ValidationFailedException;
import com.openmetrics.api.model.ExportCreate;
import com.openmetrics.api.model.ExportScheduleCreate;
import com.openmetrics.audit.Actor;
import com.openmetrics.audit.AuditLog;
import com.openmetrics.audit.Target;
import com.openmetrics.jobs.JobQueue;
import com.openmetrics.organizations.Authorization;
import com.openmetrics.organizations.OrganizationNotFoundException;
import com.openmetrics.organizations.OrganizationRole;
import com.openmetrics.sites.SiteAccess;
import com.openmetrics.storage.ObjectStorage;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Exports through the Management API: owners and admins of the site's organization create, list, read and cancel
 * them. An export of a site the user cannot see, or one that ended more than {@link #VISIBLE_AFTER_END} ago, answers
 * {@code 404 not_found}.
 */
@Service
@OnlyInRoles(Role.APP)
class Exports {

    /** The type of the jobs that run exports. */
    static final String JOB_TYPE = "export";

    /** How long an ended export stays in the list. */
    static final Duration VISIBLE_AFTER_END = Duration.ofDays(30);

    /** The most schedules a site has. */
    static final int MAX_SCHEDULES = 5;

    private final ExportRepository exports;

    private final SiteAccess sites;

    private final Authorization authorization;

    private final ObjectStorage storage;

    private final JobQueue jobs;

    private final AuditLog audit;

    private final ExportsProperties properties;

    private final ExportQueue queue;

    private final ScheduleRepository schedules;

    private final Clock clock;

    Exports(final ExportRepository exports, final SiteAccess sites, final Authorization authorization,
            final ObjectStorage storage, final JobQueue jobs, final AuditLog audit, final ExportsProperties properties,
            final ExportQueue queue, final ScheduleRepository schedules, final Clock clock) {
        this.exports = Objects.requireNonNull(exports, "exports must not be null");
        this.sites = Objects.requireNonNull(sites, "sites must not be null");
        this.authorization = Objects.requireNonNull(authorization, "authorization must not be null");
        this.storage = Objects.requireNonNull(storage, "storage must not be null");
        this.jobs = Objects.requireNonNull(jobs, "jobs must not be null");
        this.audit = Objects.requireNonNull(audit, "audit must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.queue = Objects.requireNonNull(queue, "queue must not be null");
        this.schedules = Objects.requireNonNull(schedules, "schedules must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * Creates an export and enqueues its job.
     *
     * @param userId an owner or admin of the site's organization
     * @param siteId the site
     * @param body what to export
     * @return the queued export
     * @throws ValidationFailedException if the dates are reversed or in the future, or the environment is unknown
     * @throws ExportConflictException if the organization has too many open exports, or exports are not set up
     */
    @Transactional
    ExportJob create(final UUID userId, final UUID siteId, final ExportCreate body) {
        final SiteAccess.ReadableSite site = sites.readable(userId, siteId);
        authorize(userId, site.organizationId());
        final List<FieldError> errors = new ArrayList<>();
        if (body.to().isBefore(body.from())) {
            errors.add(new FieldError("/to", "out_of_range", "Must be on or after from."));
        }
        final LocalDate today = LocalDate.now(clock.withZone(ZoneId.of(site.timezone())));
        if (body.to().isAfter(today)) {
            errors.add(new FieldError("/to", "out_of_range", "Must not be after today in the site's timezone."));
        }
        if (body.environment() != null && !sites.hasEnvironment(site, body.environment())) {
            errors.add(new FieldError("/environment", "not_found", "The site has no such environment."));
        }
        if (!errors.isEmpty()) {
            throw new ValidationFailedException(errors.toArray(FieldError[]::new));
        }
        if (!storage.enabled()) {
            throw new ExportConflictException("Exports are not set up on this server: it has no object storage.");
        }
        if (exports.lockAndCountOpen(site.organizationId()) >= properties.maxOpenPerOrganization()) {
            throw new ExportConflictException("The organization already has " + properties.maxOpenPerOrganization()
                    + " exports in progress. Wait until one has finished, or cancel one.");
        }
        return queue.queue(Actor.user(userId), site.organizationId(), siteId, userId, body.dataset().getValue(),
                body.format().getValue(), body.environment(), body.from(), body.to(), null);
    }

    /**
     * Returns a page of a site's exports, newest first.
     *
     * @param userId an owner or admin of the site's organization
     * @param siteId the site
     * @param afterId the last export of the previous page, or {@code null}
     * @param limit the most exports to return
     * @return the exports
     */
    List<ExportJob> list(final UUID userId, final UUID siteId, final @Nullable UUID afterId, final int limit) {
        final SiteAccess.ReadableSite site = sites.readable(userId, siteId);
        authorize(userId, site.organizationId());
        return exports.page(siteId, afterId, clock.instant().minus(VISIBLE_AFTER_END), limit);
    }

    /**
     * Returns an export.
     *
     * @param userId an owner or admin of the site's organization
     * @param exportId the export
     * @return the export
     * @throws ExportNotFoundException if it does not exist, ended too long ago, or the user cannot see its site
     */
    ExportJob get(final UUID userId, final UUID exportId) {
        final ExportJob export = exports.find(exportId)
                .filter(found -> found.finishedAt() == null
                        || found.finishedAt().plus(VISIBLE_AFTER_END).isAfter(clock.instant()))
                .orElseThrow(ExportNotFoundException::new);
        try {
            sites.readable(userId, export.siteId());
        } catch (final RuntimeException exception) {
            throw new ExportNotFoundException();
        }
        authorize(userId, export.organizationId());
        return export;
    }

    /**
     * Cancels an open export, or deletes the file of a succeeded one. Anything else is left as it is.
     *
     * @param userId an owner or admin of the site's organization
     * @param exportId the export
     * @throws ExportNotFoundException if it does not exist, ended too long ago, or the user cannot see its site
     */
    @Transactional
    void delete(final UUID userId, final UUID exportId) {
        final ExportJob export = get(userId, exportId);
        final Instant now = clock.instant();
        final Target target = new Target(export.organizationId(), "site", export.siteId());
        if (export.open() && exports.cancel(exportId, now)) {
            jobs.findByKey(JOB_TYPE + ":" + exportId).ifPresent(job -> jobs.cancel(job.id()));
            audit.record(Actor.user(userId), "export.cancelled", target, Map.of("export_id", exportId.toString()));
        } else if ("succeeded".equals(export.status())) {
            storage.delete(export.objectKey());
            if (exports.expire(exportId, now)) {
                audit.record(Actor.user(userId), "export.deleted", target, Map.of("export_id", exportId.toString()));
            }
        }
    }

    /**
     * Creates a schedule; its first run is after the current period ends.
     *
     * @param userId an owner or admin of the site's organization; gets the email of each run
     * @param siteId the site
     * @param body what to export and how often
     * @return the schedule
     * @throws ValidationFailedException if the environment is unknown
     * @throws ExportConflictException if the site has {@value #MAX_SCHEDULES} schedules, or exports are not set up
     */
    @Transactional
    ExportSchedule createSchedule(final UUID userId, final UUID siteId, final ExportScheduleCreate body) {
        final SiteAccess.ReadableSite site = sites.readable(userId, siteId);
        authorize(userId, site.organizationId());
        if (body.environment() != null && !sites.hasEnvironment(site, body.environment())) {
            throw new ValidationFailedException(new FieldError("/environment", "not_found",
                    "The site has no such environment."));
        }
        if (!storage.enabled()) {
            throw new ExportConflictException("Exports are not set up on this server: it has no object storage.");
        }
        if (schedules.lockAndCount(siteId) >= MAX_SCHEDULES) {
            throw new ExportConflictException("The site already has " + MAX_SCHEDULES + " export schedules.");
        }
        final String frequency = body.frequency().getValue();
        final ExportSchedule schedule = schedules.insert(site.organizationId(), siteId, userId,
                body.dataset().getValue(), body.format().getValue(), body.environment(), frequency,
                SchedulePeriods.nextRun(frequency, ZoneId.of(site.timezone()), clock.instant()));
        audit.record(Actor.user(userId), "export_schedule.created", new Target(site.organizationId(), "site", siteId),
                Map.of("schedule_id", schedule.id().toString(), "frequency", frequency));
        return schedule;
    }

    /**
     * Returns a site's schedules, oldest first.
     *
     * @param userId an owner or admin of the site's organization
     * @param siteId the site
     * @return the schedules
     */
    List<ExportSchedule> listSchedules(final UUID userId, final UUID siteId) {
        final SiteAccess.ReadableSite site = sites.readable(userId, siteId);
        authorize(userId, site.organizationId());
        return schedules.list(siteId);
    }

    /**
     * Deletes a schedule; the exports it created stay.
     *
     * @param userId an owner or admin of the site's organization
     * @param scheduleId the schedule
     * @throws ExportNotFoundException if it does not exist or the user cannot see its site
     */
    @Transactional
    void deleteSchedule(final UUID userId, final UUID scheduleId) {
        final ExportSchedule schedule = schedules.find(scheduleId).orElseThrow(ExportNotFoundException::new);
        try {
            sites.readable(userId, schedule.siteId());
        } catch (final RuntimeException exception) {
            throw new ExportNotFoundException();
        }
        authorize(userId, schedule.organizationId());
        if (schedules.delete(scheduleId)) {
            audit.record(Actor.user(userId), "export_schedule.deleted",
                    new Target(schedule.organizationId(), "site", schedule.siteId()),
                    Map.of("schedule_id", scheduleId.toString()));
        }
    }

    /**
     * Returns a fresh download link of a succeeded export whose file still exists, for a user. Handing out the link is
     * audited ({@code export.link_issued}) once per user and export while a link stays valid, so lists that are read
     * again and again do not fill the audit log.
     *
     * @param userId the user who gets the link
     * @param export the export
     * @return the link and when it stops working, or {@code null}
     */
    @Nullable Link link(final UUID userId, final ExportJob export) {
        final Link link = link(export, storage, properties, clock.instant());
        if (link != null) {
            audit.recordOnce(Actor.user(userId), "export.link_issued",
                    Target.of(export.organizationId(), "export", export.id()),
                    Map.of("site_id", export.siteId().toString()), properties.linkValidity());
        }
        return link;
    }

    /**
     * A download link.
     *
     * @param url the link
     * @param expiresAt when it stops working
     */
    record Link(URI url, Instant expiresAt) {
    }

    /** A link valid for {@link ExportsProperties#linkValidity()}, but not after the file is deleted. */
    static @Nullable Link link(final ExportJob export, final ObjectStorage storage, final ExportsProperties properties,
            final Instant now) {
        if (!export.downloadable(now) || !storage.enabled()) {
            return null;
        }
        final Instant fileGone = Objects.requireNonNull(export.expiresAt());
        final Instant expiresAt = now.plus(properties.linkValidity()).isBefore(fileGone)
                ? now.plus(properties.linkValidity()) : fileGone;
        final Duration validity = Duration.between(now, expiresAt).plusSeconds(1).withNanos(0);
        return new Link(storage.downloadLink(export.objectKey(), validity, export.fileName()),
                now.plus(validity));
    }

    private void authorize(final UUID userId, final UUID organizationId) {
        try {
            authorization.authorize(userId, organizationId, OrganizationRole::canManageSite);
        } catch (final OrganizationNotFoundException exception) {
            throw new ExportNotFoundException();
        }
    }
}
