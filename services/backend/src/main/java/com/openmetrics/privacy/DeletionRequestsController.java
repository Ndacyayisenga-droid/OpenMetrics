package com.openmetrics.privacy;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.api.DeletionRequestsApi;
import com.openmetrics.identity.UserProfiles;
import com.openmetrics.organizations.Authorization;
import com.openmetrics.organizations.OrganizationNotFoundException;
import com.openmetrics.organizations.OrganizationRole;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Deletion requests endpoint of the contract ({@link DeletionRequestsApi}): a site deletion is visible to every
 * member of the site's organization until {@link #VISIBLE_AFTER_END} after it completed or was cancelled. An account
 * deletion is never visible here: the account is disabled at once. Everything else answers {@code 404 not_found}.
 */
@RestController
@OnlyInRoles(Role.APP)
class DeletionRequestsController implements DeletionRequestsApi {

    static final Duration VISIBLE_AFTER_END = Duration.ofDays(90);

    private final UserProfiles userProfiles;

    private final Authorization authorization;

    private final DeletionRequests requests;

    private final Clock clock;

    DeletionRequestsController(final UserProfiles userProfiles, final Authorization authorization,
            final DeletionRequests requests, final Clock clock) {
        this.userProfiles = Objects.requireNonNull(userProfiles, "userProfiles must not be null");
        this.authorization = Objects.requireNonNull(authorization, "authorization must not be null");
        this.requests = Objects.requireNonNull(requests, "requests must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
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
