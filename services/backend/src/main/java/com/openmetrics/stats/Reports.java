package com.openmetrics.stats;

import com.openmetrics.FieldError;
import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.ValidationFailedException;
import com.openmetrics.api.model.ReportDefinition;
import com.openmetrics.audit.Actor;
import com.openmetrics.audit.AuditLog;
import com.openmetrics.audit.Target;
import com.openmetrics.sites.SiteAccess;
import com.openmetrics.sites.SiteAccess.ReadableSite;
import com.openmetrics.stats.ReportRepository.StoredReport;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Custom reports (contracts/openapi.yaml, Reports tag): saved report definitions of a site, shared by everyone who
 * can read it. Every member saves reports and changes or deletes their own; owners and admins change and delete any.
 * Definitions are checked against the allow-lists of their type ({@link ReportDefinitions}), so a saved report always
 * runs as its Stats API operation.
 */
@Service
@OnlyInRoles(Role.APP)
class Reports {

    /** A site has at most this many reports (contracts/openapi.yaml, {@code ReportList.data}). */
    static final int MAX_REPORTS = 100;

    /** A name has at most this many characters (contracts/openapi.yaml, {@code ReportName}). */
    static final int MAX_NAME_LENGTH = 60;

    /** The pointer of the definition in the request body. */
    static final String DEFINITION = "/definition";

    private static final String NOT_FOUND = "No report with this ID.";

    private static final String NAME_IN_USE = "The site already has a report with this name.";

    private final SiteAccess siteAccess;

    private final ReportRepository reports;

    private final AuditLog auditLog;

    private final Clock clock;

    @Autowired
    Reports(final SiteAccess siteAccess, final ReportRepository reports, final AuditLog auditLog) {
        this(siteAccess, reports, auditLog, Clock.systemUTC());
    }

    Reports(final SiteAccess siteAccess, final ReportRepository reports, final AuditLog auditLog,
            final Clock clock) {
        this.siteAccess = Objects.requireNonNull(siteAccess, "siteAccess must not be null");
        this.reports = Objects.requireNonNull(reports, "reports must not be null");
        this.auditLog = Objects.requireNonNull(auditLog, "auditLog must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /** The site's reports, each with whether the user may change and delete it. */
    List<ListedReport> list(final UUID userId, final UUID siteId) {
        siteAccess.readable(userId, siteId);
        final boolean manageable = siteAccess.manageable(userId, siteId);
        return reports.list(siteId).stream()
                .map(report -> new ListedReport(report, manageable || userId.equals(report.createdBy())))
                .toList();
    }

    /** A report of the site, with whether the user may change and delete it. */
    ListedReport get(final UUID userId, final UUID siteId, final UUID reportId) {
        siteAccess.readable(userId, siteId);
        final StoredReport report = reports.find(siteId, reportId)
                .orElseThrow(() -> new ReportNotFoundException(NOT_FOUND));
        return new ListedReport(report, userId.equals(report.createdBy()) || siteAccess.manageable(userId, siteId));
    }

    @Transactional
    StoredReport create(final UUID userId, final UUID siteId, final String name, final ReportDefinition definition) {
        final ReadableSite site = siteAccess.readable(userId, siteId);
        final String validName = validName(name);
        final ReportSpec spec = check(site, definition);
        reports.lock(siteId);
        if (reports.count(siteId) >= MAX_REPORTS) {
            throw new ReportConflictException("A site has at most " + MAX_REPORTS + " reports. "
                    + "Delete one to save another.");
        }
        final StoredReport created;
        try {
            created = reports.create(siteId, validName, spec, userId);
        } catch (final DuplicateKeyException exception) {
            throw new ReportConflictException(NAME_IN_USE);
        }
        auditLog.record(Actor.user(userId), "report.created", Target.of(site.organizationId(), "site", siteId),
                Map.of("report_id", created.id().toString()));
        return created;
    }

    @Transactional
    StoredReport update(final UUID userId, final UUID siteId, final UUID reportId, final String name,
            final ReportDefinition definition) {
        final ReadableSite site = siteAccess.readable(userId, siteId);
        editable(userId, siteId, reportId);
        final String validName = validName(name);
        final ReportSpec spec = check(site, definition);
        final StoredReport updated;
        try {
            updated = reports.update(siteId, reportId, validName, spec)
                    .orElseThrow(() -> new ReportNotFoundException(NOT_FOUND));
        } catch (final DuplicateKeyException exception) {
            throw new ReportConflictException(NAME_IN_USE);
        }
        auditLog.record(Actor.user(userId), "report.updated", Target.of(site.organizationId(), "site", siteId),
                Map.of("report_id", reportId.toString()));
        return updated;
    }

    @Transactional
    void delete(final UUID userId, final UUID siteId, final UUID reportId) {
        final ReadableSite site = siteAccess.readable(userId, siteId);
        editable(userId, siteId, reportId);
        if (!reports.delete(siteId, reportId)) {
            throw new ReportNotFoundException(NOT_FOUND);
        }
        auditLog.record(Actor.user(userId), "report.deleted", Target.of(site.organizationId(), "site", siteId),
                Map.of("report_id", reportId.toString()));
    }

    /** Checks that the report exists and that the user saved it or manages the site. */
    private void editable(final UUID userId, final UUID siteId, final UUID reportId) {
        final StoredReport report = reports.find(siteId, reportId)
                .orElseThrow(() -> new ReportNotFoundException(NOT_FOUND));
        if (!userId.equals(report.createdBy()) && !siteAccess.manageable(userId, siteId)) {
            throw new ReportForbiddenException("Members change and delete only the reports they saved.");
        }
    }

    /** Checks the definition, including that a custom range lies in the site's retention period. */
    private ReportSpec check(final ReadableSite site, final ReportDefinition definition) {
        final ReportSpec spec = ReportDefinitions.read(definition, DEFINITION,
                environment -> siteAccess.hasEnvironment(site, environment));
        ReportDefinitions.range(spec, site, clock, DEFINITION);
        return spec;
    }

    private static String validName(final String name) {
        final String trimmed = name.strip();
        if (trimmed.isEmpty() || trimmed.length() > MAX_NAME_LENGTH) {
            throw new ValidationFailedException(new FieldError("/name", FieldError.INVALID_FORMAT,
                    "A report name has 1 to " + MAX_NAME_LENGTH + " characters, not only spaces."));
        }
        return trimmed;
    }

    /**
     * A report as one user sees it.
     *
     * @param report the report
     * @param editable whether the user may change and delete it
     */
    record ListedReport(StoredReport report, boolean editable) {

        /** Checks that the report is not null. */
        ListedReport {
            Objects.requireNonNull(report, "report must not be null");
        }
    }
}
