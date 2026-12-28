package com.openmetrics.support;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.api.SupportAccessApi;
import com.openmetrics.api.model.SupportGrantCreate;
import com.openmetrics.api.model.SupportGrantList;
import com.openmetrics.api.model.SuspensionList;
import com.openmetrics.identity.UserProfiles;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Support access endpoints of the contract ({@link SupportAccessApi}): owners grant and revoke staff access to
 * their analytics, owners and admins list the grants with their views, and every member sees the suspensions of
 * event collection.
 */
@RestController
@OnlyInRoles(Role.APP)
class SupportAccessController implements SupportAccessApi {

    private final UserProfiles userProfiles;

    private final SupportGrants grants;

    private final Suspensions suspensions;

    private final Clock clock;

    SupportAccessController(final UserProfiles userProfiles, final SupportGrants grants,
            final Suspensions suspensions, final Clock clock) {
        this.userProfiles = Objects.requireNonNull(userProfiles, "userProfiles must not be null");
        this.grants = Objects.requireNonNull(grants, "grants must not be null");
        this.suspensions = Objects.requireNonNull(suspensions, "suspensions must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Override
    public ResponseEntity<SupportGrantList> listSupportGrants(final UUID organizationId) {
        final Instant now = clock.instant();
        return ResponseEntity.ok(new SupportGrantList(grants.list(userProfiles.current().id(), organizationId)
                .stream().map(grant -> toApi(grant, now)).toList()));
    }

    @Override
    public ResponseEntity<com.openmetrics.api.model.SupportGrant> createSupportGrant(final UUID organizationId,
            final SupportGrantCreate body, final @Nullable String idempotencyKey) {
        final SupportGrant grant = grants.grant(userProfiles.current().id(), organizationId, body.siteId(),
                body.hours(), body.note());
        return ResponseEntity.status(HttpStatus.CREATED).body(toApi(grant, clock.instant()));
    }

    @Override
    public ResponseEntity<com.openmetrics.api.model.SupportGrant> revokeSupportGrant(final UUID organizationId,
            final UUID grantId, final @Nullable String idempotencyKey) {
        return ResponseEntity.ok(toApi(grants.revoke(userProfiles.current().id(), organizationId, grantId),
                clock.instant()));
    }

    @Override
    public ResponseEntity<SuspensionList> listSuspensions(final UUID organizationId) {
        return ResponseEntity.ok(new SuspensionList(suspensions.listForMember(userProfiles.current().id(),
                organizationId).stream().map(SupportAccessController::toApi).toList()));
    }

    private static com.openmetrics.api.model.SupportGrant toApi(final SupportGrant grant, final Instant now) {
        return new com.openmetrics.api.model.SupportGrant(grant.id(), grant.siteId(), grant.note(), grant.grantedBy(),
                utc(grant.createdAt()), utc(grant.expiresAt()), utcOrNull(grant.revokedAt()), grant.inForce(now),
                grant.views(), utcOrNull(grant.lastViewedAt()));
    }

    private static com.openmetrics.api.model.Suspension toApi(final Suspension suspension) {
        return new com.openmetrics.api.model.Suspension(suspension.id(), suspension.siteId(), suspension.notice(),
                utc(suspension.createdAt()), utcOrNull(suspension.liftedAt()), suspension.inForce());
    }

    private static OffsetDateTime utc(final Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }

    private static @Nullable OffsetDateTime utcOrNull(final @Nullable Instant instant) {
        return instant == null ? null : utc(instant);
    }
}
