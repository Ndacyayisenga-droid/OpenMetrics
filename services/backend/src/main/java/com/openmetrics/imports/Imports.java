package com.openmetrics.imports;

import com.openmetrics.FieldError;
import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.ValidationFailedException;
import com.openmetrics.api.model.ImportCreate;
import com.openmetrics.audit.Actor;
import com.openmetrics.audit.AuditLog;
import com.openmetrics.audit.Target;
import com.openmetrics.jobs.JobQueue;
import com.openmetrics.jobs.JobRequest;
import com.openmetrics.organizations.Authorization;
import com.openmetrics.organizations.OrganizationNotFoundException;
import com.openmetrics.organizations.OrganizationRole;
import com.openmetrics.sites.SiteAccess;
import com.openmetrics.storage.ObjectStorage;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalLong;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Imports through the Management API: owners and admins of the site's organization create, start, list, read and
 * cancel them. An import of a site the user cannot see answers {@code 404 not_found}.
 */
@Service
@OnlyInRoles(Role.APP)
class Imports {

    /** The type of the jobs that run imports. */
    static final String JOB_TYPE = "import";

    /** The environment of an import that names none. */
    static final String DEFAULT_ENVIRONMENT = "production";

    private final ImportRepository imports;

    private final SiteAccess sites;

    private final Authorization authorization;

    private final ObjectStorage storage;

    private final JobQueue jobs;

    private final AuditLog audit;

    private final ImportsProperties properties;

    private final Clock clock;

    Imports(final ImportRepository imports, final SiteAccess sites, final Authorization authorization,
            final ObjectStorage storage, final JobQueue jobs, final AuditLog audit, final ImportsProperties properties,
            final Clock clock) {
        this.imports = Objects.requireNonNull(imports, "imports must not be null");
        this.sites = Objects.requireNonNull(sites, "sites must not be null");
        this.authorization = Objects.requireNonNull(authorization, "authorization must not be null");
        this.storage = Objects.requireNonNull(storage, "storage must not be null");
        this.jobs = Objects.requireNonNull(jobs, "jobs must not be null");
        this.audit = Objects.requireNonNull(audit, "audit must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * Creates an import awaiting its upload.
     *
     * @param userId an owner or admin of the site's organization
     * @param siteId the site
     * @param body the file to import
     * @return the import
     * @throws ValidationFailedException if the environment is unknown or the file too large
     * @throws ImportConflictException if the organization has too many open imports, or imports are not set up
     */
    @Transactional
    ImportJob create(final UUID userId, final UUID siteId, final ImportCreate body) {
        final SiteAccess.ReadableSite site = sites.readable(userId, siteId);
        authorize(userId, site.organizationId());
        final String environment = body.environment() == null ? DEFAULT_ENVIRONMENT : body.environment();
        if (!sites.hasEnvironment(site, environment)) {
            throw new ValidationFailedException(new FieldError("/environment", "not_found",
                    "The site has no such environment."));
        }
        if (body.sizeBytes() > properties.maxFileBytes()) {
            throw new ValidationFailedException(new FieldError("/size_bytes", "out_of_range",
                    "Must be at most " + properties.maxFileBytes() + " bytes."));
        }
        if (!storage.enabled()) {
            throw new ImportConflictException("Imports are not set up on this server: it has no object storage.");
        }
        if (imports.lockAndCountOpen(site.organizationId()) >= properties.maxOpenPerOrganization()) {
            throw new ImportConflictException("The organization already has an import in progress. Wait until it "
                    + "has finished, or cancel it.");
        }
        final ImportJob created = imports.insert(site.organizationId(), siteId, userId, body.source().getValue(),
                environment, body.fileName(), body.sizeBytes(), clock.instant().plus(properties.uploadValidity()));
        audit.record(Actor.user(userId), "import.created", new Target(site.organizationId(), "site", siteId),
                Map.of("import_id", created.id().toString(), "source", created.source(), "environment", environment));
        return created;
    }

    /**
     * Returns a page of a site's imports, newest first.
     *
     * @param userId an owner or admin of the site's organization
     * @param siteId the site
     * @param afterId the last import of the previous page, or {@code null}
     * @param limit the most imports to return
     * @return the imports
     */
    List<ImportJob> list(final UUID userId, final UUID siteId, final @Nullable UUID afterId, final int limit) {
        final SiteAccess.ReadableSite site = sites.readable(userId, siteId);
        authorize(userId, site.organizationId());
        return imports.page(siteId, afterId, limit);
    }

    /**
     * Returns an import.
     *
     * @param userId an owner or admin of the site's organization
     * @param importId the import
     * @return the import
     * @throws ImportNotFoundException if it does not exist, or the user cannot see its site
     */
    ImportJob get(final UUID userId, final UUID importId) {
        final ImportJob found = imports.find(importId).orElseThrow(ImportNotFoundException::new);
        try {
            sites.readable(userId, found.siteId());
        } catch (final RuntimeException exception) {
            throw new ImportNotFoundException();
        }
        authorize(userId, found.organizationId());
        return found;
    }

    /**
     * Queues an uploaded import. An import that is queued or has ended is returned as it is.
     *
     * @param userId an owner or admin of the site's organization
     * @param importId the import
     * @return the import
     * @throws ImportNotFoundException if it does not exist, or the user cannot see its site
     * @throws ImportConflictException if it was cancelled, its upload link expired, or its file is missing or of
     *     another size
     */
    @Transactional
    ImportJob start(final UUID userId, final UUID importId) {
        get(userId, importId);
        final ImportJob locked = imports.lock(importId).orElseThrow(ImportNotFoundException::new);
        if ("cancelled".equals(locked.status())) {
            throw new ImportConflictException("The import was cancelled. Create a new one.");
        }
        if (!"awaiting_upload".equals(locked.status())) {
            return locked;
        }
        if (!storage.enabled()) {
            throw new ImportConflictException("Imports are not set up on this server: it has no object storage.");
        }
        final OptionalLong size = storage.size(locked.objectKey());
        if (size.isEmpty()) {
            if (!clock.instant().isBefore(locked.uploadExpiresAt())) {
                throw new ImportConflictException("The upload link has expired. Create a new import.");
            }
            throw new ImportConflictException("The file is not uploaded yet. Upload it to upload_url first.");
        }
        if (size.getAsLong() != locked.sizeBytes()) {
            throw new ImportConflictException("The uploaded file has " + size.getAsLong() + " bytes, not "
                    + locked.sizeBytes() + " as announced. Create a new import.");
        }
        imports.queue(importId);
        jobs.enqueue(JobRequest.of(JOB_TYPE, Map.of("import_id", importId.toString()))
                .withKey(JOB_TYPE + ":" + importId));
        audit.record(Actor.user(userId), "import.started", new Target(locked.organizationId(), "site",
                locked.siteId()), Map.of("import_id", importId.toString()));
        return imports.find(importId).orElseThrow(ImportNotFoundException::new);
    }

    /**
     * Cancels an import awaiting its upload or queued, and deletes its file. One that has ended is left as it is.
     *
     * @param userId an owner or admin of the site's organization
     * @param importId the import
     * @throws ImportNotFoundException if it does not exist, or the user cannot see its site
     * @throws ImportConflictException if it is running
     */
    @Transactional
    void delete(final UUID userId, final UUID importId) {
        get(userId, importId);
        final ImportJob locked = imports.lock(importId).orElseThrow(ImportNotFoundException::new);
        if ("running".equals(locked.status())) {
            throw new ImportConflictException("A running import cannot be cancelled.");
        }
        if (imports.cancel(importId, clock.instant())) {
            jobs.findByKey(JOB_TYPE + ":" + importId).ifPresent(job -> jobs.cancel(job.id()));
            if (storage.enabled()) {
                storage.delete(locked.objectKey());
            }
            audit.record(Actor.user(userId), "import.cancelled", new Target(locked.organizationId(), "site",
                    locked.siteId()), Map.of("import_id", importId.toString()));
        }
    }

    /**
     * Returns the upload link of an import awaiting its upload, valid until its upload deadline.
     *
     * @param job the import
     * @return the link, or {@code null}
     */
    @Nullable URI uploadLink(final ImportJob job) {
        final Instant now = clock.instant();
        if (!"awaiting_upload".equals(job.status()) || !now.isBefore(job.uploadExpiresAt()) || !storage.enabled()) {
            return null;
        }
        final Duration validity = Duration.between(now, job.uploadExpiresAt());
        return storage.uploadLink(job.objectKey(), Duration.ofSeconds(Math.max(1, validity.toSeconds())),
                job.sizeBytes());
    }

    private void authorize(final UUID userId, final UUID organizationId) {
        try {
            authorization.authorize(userId, organizationId, OrganizationRole::canManageSite);
        } catch (final OrganizationNotFoundException exception) {
            throw new ImportNotFoundException();
        }
    }
}
