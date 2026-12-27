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
import com.openmetrics.stats.SegmentRepository.StoredSegment;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Saved segments (contracts/openapi.yaml, Segments tag): filter combinations of a site, shared by everyone who can
 * read it. Every member saves segments and deletes their own; owners, admins and editors delete any. Filters are validated
 * like the Stats API's {@code filter} parameters, so a saved segment always applies.
 */
@Service
@OnlyInRoles(Role.APP)
class Segments {

    /** A site has at most this many segments (contracts/openapi.yaml, {@code SegmentList.data}). */
    static final int MAX_SEGMENTS = 50;

    /** A name has at most this many characters (contracts/openapi.yaml, {@code SegmentName}). */
    static final int MAX_NAME_LENGTH = 60;

    private static final String NOT_FOUND = "No saved segment with this ID.";

    private final SiteAccess siteAccess;

    private final SegmentRepository segments;

    private final AuditLog auditLog;

    Segments(final SiteAccess siteAccess, final SegmentRepository segments, final AuditLog auditLog) {
        this.siteAccess = Objects.requireNonNull(siteAccess, "siteAccess must not be null");
        this.segments = Objects.requireNonNull(segments, "segments must not be null");
        this.auditLog = Objects.requireNonNull(auditLog, "auditLog must not be null");
    }

    /** The site's segments, each with whether the user may delete it. */
    List<ListedSegment> list(final UUID userId, final UUID siteId) {
        final boolean editable = siteAccess.editable(userId, siteId);
        return segments.list(siteId).stream()
                .map(segment -> new ListedSegment(segment, editable || userId.equals(segment.createdBy())))
                .toList();
    }

    @Transactional
    StoredSegment create(final UUID userId, final UUID siteId, final String name, final List<String> filters) {
        final ReadableSite site = siteAccess.readable(userId, siteId);
        final String validName = validName(name);
        if (Filters.parse(filters, "/filters").isEmpty()) {
            throw new ValidationFailedException(new FieldError("/filters", "out_of_range",
                    "A segment has 1 to " + Filters.MAX + " filters."));
        }
        segments.lock(siteId);
        if (segments.count(siteId) >= MAX_SEGMENTS) {
            throw new SegmentConflictException("A site has at most " + MAX_SEGMENTS + " saved segments. "
                    + "Delete one to save another.");
        }
        final StoredSegment created;
        try {
            created = segments.create(siteId, validName, filters, userId);
        } catch (final DuplicateKeyException exception) {
            throw new SegmentConflictException("The site already has a segment with this name.");
        }
        auditLog.record(Actor.user(userId), "segment.created", Target.of(site.organizationId(), "site", siteId),
                Map.of("segment_id", created.id().toString()));
        return created;
    }

    @Transactional
    void delete(final UUID userId, final UUID siteId, final UUID segmentId) {
        final ReadableSite site = siteAccess.readable(userId, siteId);
        final StoredSegment segment = segments.find(siteId, segmentId)
                .orElseThrow(() -> new SegmentNotFoundException(NOT_FOUND));
        if (!userId.equals(segment.createdBy()) && !siteAccess.editable(userId, siteId)) {
            throw new SegmentNotDeletableException("Viewers can delete only the segments they saved.");
        }
        if (!segments.delete(siteId, segmentId)) {
            throw new SegmentNotFoundException(NOT_FOUND);
        }
        auditLog.record(Actor.user(userId), "segment.deleted", Target.of(site.organizationId(), "site", siteId),
                Map.of("segment_id", segmentId.toString()));
    }

    private static String validName(final String name) {
        final String trimmed = name.strip();
        if (trimmed.isEmpty() || trimmed.length() > MAX_NAME_LENGTH) {
            throw new ValidationFailedException(new FieldError("/name", FieldError.INVALID_FORMAT,
                    "A segment name has 1 to " + MAX_NAME_LENGTH + " characters, not only spaces."));
        }
        return trimmed;
    }

    /**
     * A segment as one user sees it.
     *
     * @param segment the segment
     * @param deletable whether the user may delete it
     */
    record ListedSegment(StoredSegment segment, boolean deletable) {

        /** Checks that the segment is not null. */
        ListedSegment {
            Objects.requireNonNull(segment, "segment must not be null");
        }
    }
}
