package com.openmetrics.privacy;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.PageCursor;
import com.openmetrics.Role;
import com.openmetrics.api.DeletionRequestsApi;
import com.openmetrics.api.model.DeletionCriteria;
import com.openmetrics.api.model.DeletionRequestPage;
import com.openmetrics.identity.UserProfiles;
import com.openmetrics.organizations.Authorization;
import com.openmetrics.organizations.OrganizationNotFoundException;
import com.openmetrics.organizations.OrganizationRole;
import java.time.Clock;
import java.time.Duration;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Deletion requests endpoints of the contract ({@link DeletionRequestsApi}): owners and admins delete part of a
 * site's data ({@link DataDeletions}). A site or data deletion is visible to every member of the site's organization
 * until {@link #VISIBLE_AFTER_END} after it completed or was cancelled. An account deletion is never visible here:
 * the account is disabled at once. Everything else answers {@code 404 not_found}.
 */
@RestController
@OnlyInRoles(Role.APP)
class DeletionRequestsController implements DeletionRequestsApi {

    static final Duration VISIBLE_AFTER_END = Duration.ofDays(90);

    private final UserProfiles userProfiles;

    private final Authorization authorization;

    private final DeletionRequests requests;

    private final DataDeletions dataDeletions;

    private final Clock clock;

    DeletionRequestsController(final UserProfiles userProfiles, final Authorization authorization,
            final DeletionRequests requests, final DataDeletions dataDeletions, final Clock clock) {
        this.userProfiles = Objects.requireNonNull(userProfiles, "userProfiles must not be null");
        this.authorization = Objects.requireNonNull(authorization, "authorization must not be null");
        this.requests = Objects.requireNonNull(requests, "requests must not be null");
        this.dataDeletions = Objects.requireNonNull(dataDeletions, "dataDeletions must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Override
    public ResponseEntity<com.openmetrics.api.model.DeletionRequest> createDeletionRequest(final UUID siteId,
            final DeletionCriteria deletionCriteria, final @Nullable String idempotencyKey) {
        final DeletionRequest request = dataDeletions.request(userProfiles.current().id(), siteId, deletionCriteria);
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .location(URI.create("/api/v1/deletion-requests/" + request.id()))
                .body(request.toApi());
    }

    @Override
    public ResponseEntity<DeletionRequestPage> listDeletionRequests(final UUID siteId, final Integer limit,
            final @Nullable String cursor) {
        final Instant now = clock.instant();
        final UUID afterId = cursor == null ? null : PageCursor.parse(cursor, now).lastId();
        final List<DeletionRequest> rows = dataDeletions.list(userProfiles.current().id(), siteId, afterId, now,
                limit + 1);
        final List<DeletionRequest> page = rows.subList(0, Math.min(limit, rows.size()));
        final String nextCursor = rows.size() > limit ? new PageCursor(page.getLast().id(), now).encode() : null;
        return ResponseEntity.ok(new DeletionRequestPage(page.stream().map(DeletionRequest::toApi).toList(),
                nextCursor));
    }

    @Override
    public ResponseEntity<com.openmetrics.api.model.DeletionRequest> getDeletionRequest(final UUID deletionRequestId) {
        final DeletionRequest request = requests.find(deletionRequestId)
                .filter(found -> found.organizationId() != null && visible(found, clock.instant()))
                .orElseThrow(DeletionRequestNotFoundException::new);
        try {
            authorization.authorize(userProfiles.current().id(), Objects.requireNonNull(request.organizationId()),
                    OrganizationRole::canReadSite);
        } catch (final OrganizationNotFoundException exception) {
            throw new DeletionRequestNotFoundException();
        }
        return ResponseEntity.ok(request.toApi());
    }

    /** Whether the request is open, or ended less than {@link #VISIBLE_AFTER_END} ago. */
    static boolean visible(final DeletionRequest request, final Instant now) {
        final Instant ended = request.completedAt() != null ? request.completedAt() : request.cancelledAt();
        return ended == null || ended.plus(VISIBLE_AFTER_END).isAfter(now);
    }
}
