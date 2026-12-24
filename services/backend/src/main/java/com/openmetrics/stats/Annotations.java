package com.openmetrics.stats;

import com.openmetrics.FieldError;
import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.ValidationFailedException;
import com.openmetrics.audit.Actor;
import com.openmetrics.audit.AuditLog;
import com.openmetrics.audit.Target;
import com.openmetrics.sites.SiteAccess;
import com.openmetrics.sites.SiteAccess.ReadableSite;
import com.openmetrics.stats.AnnotationRepository.StoredAnnotation;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Annotations (contracts/openapi.yaml, Annotations tag): notes on one day of a site's charts. Every member adds
 * annotations and changes or deletes their own; owners and admins change and delete any. The day is a date in the
 * site's timezone, so it stays on the day it names whatever the timezone.
 */
@Service
@OnlyInRoles(Role.APP)
class Annotations {

    /** A site has at most this many annotations (contracts/openapi.yaml, {@code AnnotationList.data}). */
    static final int MAX_ANNOTATIONS = 500;

    /** A text has at most this many characters (contracts/openapi.yaml, {@code AnnotationText}). */
    static final int MAX_TEXT_LENGTH = 120;

    /** The first day an annotation may have (contracts/openapi.yaml, {@code AnnotationDate}). */
    static final LocalDate FIRST_DATE = LocalDate.of(2000, 1, 1);

    /** The last day an annotation may have. */
    static final LocalDate LAST_DATE = LocalDate.of(2099, 12, 31);

    private static final String NOT_FOUND = "No annotation with this ID.";

    private final SiteAccess siteAccess;

    private final AnnotationRepository annotations;

    private final AuditLog auditLog;

    Annotations(final SiteAccess siteAccess, final AnnotationRepository annotations, final AuditLog auditLog) {
        this.siteAccess = Objects.requireNonNull(siteAccess, "siteAccess must not be null");
        this.annotations = Objects.requireNonNull(annotations, "annotations must not be null");
        this.auditLog = Objects.requireNonNull(auditLog, "auditLog must not be null");
    }

    /** The site's annotations, each with whether the user may change and delete it. */
    List<ListedAnnotation> list(final UUID userId, final UUID siteId) {
        // manageable also checks that the user may read the site
        final boolean manageable = siteAccess.manageable(userId, siteId);
        return annotations.list(siteId).stream()
                .map(annotation -> new ListedAnnotation(annotation,
                        manageable || userId.equals(annotation.createdBy())))
                .toList();
    }

    @Transactional
    StoredAnnotation create(final UUID userId, final UUID siteId, final LocalDate date, final String text) {
        final ReadableSite site = siteAccess.readable(userId, siteId);
        final LocalDate validDate = validDate(date);
        final String validText = validText(text);
        annotations.lock(siteId);
        if (annotations.count(siteId) >= MAX_ANNOTATIONS) {
            throw new AnnotationConflictException("A site has at most " + MAX_ANNOTATIONS + " annotations. "
                    + "Delete one to add another.");
        }
        final StoredAnnotation created = annotations.create(siteId, validDate, validText, userId);
        auditLog.record(Actor.user(userId), "annotation.created", Target.of(site.organizationId(), "site", siteId),
                Map.of("annotation_id", created.id().toString()));
        return created;
    }

    @Transactional
    StoredAnnotation update(final UUID userId, final UUID siteId, final UUID annotationId,
            final @Nullable LocalDate date, final @Nullable String text) {
        if (date == null && text == null) {
            throw new ValidationFailedException(new FieldError("", "required", "Send at least one of date and text."));
        }
        final ReadableSite site = siteAccess.readable(userId, siteId);
        final StoredAnnotation current = editable(userId, siteId, annotationId, "change");
        final StoredAnnotation changed = annotations.update(siteId, annotationId,
                date == null ? current.date() : validDate(date), text == null ? current.text() : validText(text))
                .orElseThrow(() -> new AnnotationNotFoundException(NOT_FOUND));
        auditLog.record(Actor.user(userId), "annotation.changed", Target.of(site.organizationId(), "site", siteId),
                Map.of("annotation_id", annotationId.toString()));
        return changed;
    }

    @Transactional
    void delete(final UUID userId, final UUID siteId, final UUID annotationId) {
        final ReadableSite site = siteAccess.readable(userId, siteId);
        editable(userId, siteId, annotationId, "delete");
        if (!annotations.delete(siteId, annotationId)) {
            throw new AnnotationNotFoundException(NOT_FOUND);
        }
        auditLog.record(Actor.user(userId), "annotation.deleted", Target.of(site.organizationId(), "site", siteId),
                Map.of("annotation_id", annotationId.toString()));
    }

    /** The annotation, if the user added it or manages the site; the site must be readable to the user. */
    private StoredAnnotation editable(final UUID userId, final UUID siteId, final UUID annotationId,
            final String action) {
        final StoredAnnotation annotation = annotations.find(siteId, annotationId)
                .orElseThrow(() -> new AnnotationNotFoundException(NOT_FOUND));
        if (!userId.equals(annotation.createdBy()) && !siteAccess.manageable(userId, siteId)) {
            throw new AnnotationForbiddenException("Viewers can " + action + " only the annotations they added.");
        }
        return annotation;
    }

    private static LocalDate validDate(final LocalDate date) {
        if (date.isBefore(FIRST_DATE) || date.isAfter(LAST_DATE)) {
            throw new ValidationFailedException(new FieldError("/date", "out_of_range",
                    "An annotation's date is from " + FIRST_DATE + " to " + LAST_DATE + "."));
        }
        return date;
    }

    private static String validText(final String text) {
        final String trimmed = text.strip();
        if (trimmed.isEmpty() || trimmed.length() > MAX_TEXT_LENGTH) {
            throw new ValidationFailedException(new FieldError("/text", FieldError.INVALID_FORMAT,
                    "An annotation has 1 to " + MAX_TEXT_LENGTH + " characters, not only spaces."));
        }
        return trimmed;
    }

    /**
     * An annotation as one user sees it.
     *
     * @param annotation the annotation
     * @param editable whether the user may change and delete it
     */
    record ListedAnnotation(StoredAnnotation annotation, boolean editable) {

        /** Checks that the annotation is not null. */
        ListedAnnotation {
            Objects.requireNonNull(annotation, "annotation must not be null");
        }
    }
}
