package com.openmetrics.stats;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.api.SegmentsApi;
import com.openmetrics.api.model.Segment;
import com.openmetrics.api.model.SegmentCreate;
import com.openmetrics.api.model.SegmentList;
import com.openmetrics.identity.UserProfiles;
import com.openmetrics.stats.SegmentRepository.StoredSegment;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Segments endpoints of the contract ({@link SegmentsApi}): list, save and delete a site's saved segments. The
 * {@code Idempotency-Key} header is handled before the request gets here (identity module).
 */
@RestController
@OnlyInRoles(Role.APP)
class SegmentsController implements SegmentsApi {

    private final UserProfiles userProfiles;

    private final Segments segments;

    SegmentsController(final UserProfiles userProfiles, final Segments segments) {
        this.userProfiles = Objects.requireNonNull(userProfiles, "userProfiles must not be null");
        this.segments = Objects.requireNonNull(segments, "segments must not be null");
    }

    @Override
    public ResponseEntity<SegmentList> listSegments(final UUID siteId) {
        return ResponseEntity.ok(new SegmentList(segments.list(userProfiles.current().id(), siteId).stream()
                .map(listed -> segment(listed.segment(), listed.deletable())).toList()));
    }

    @Override
    public ResponseEntity<Segment> createSegment(final UUID siteId, final SegmentCreate segmentCreate,
            final @Nullable String idempotencyKey) {
        final StoredSegment created = segments.create(userProfiles.current().id(), siteId, segmentCreate.name(),
                segmentCreate.filters());
        return ResponseEntity.status(HttpStatus.CREATED).body(segment(created, true));
    }

    @Override
    public ResponseEntity<Void> deleteSegment(final UUID siteId, final UUID segmentId,
            final @Nullable String idempotencyKey) {
        segments.delete(userProfiles.current().id(), siteId, segmentId);
        return ResponseEntity.noContent().build();
    }

    private static Segment segment(final StoredSegment segment, final boolean deletable) {
        return new Segment(segment.id(), segment.name(), segment.filters(), deletable,
                segment.createdAt().atOffset(ZoneOffset.UTC));
    }
}
