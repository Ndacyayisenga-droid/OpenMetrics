package com.openelements.openmetrics.stats;

import com.openelements.openmetrics.OnlyInRoles;
import com.openelements.openmetrics.Role;
import com.openelements.openmetrics.api.InstallationApi;
import com.openelements.openmetrics.api.model.Installation;
import com.openelements.openmetrics.api.model.Installation.StatusEnum;
import com.openelements.openmetrics.identity.UserProfiles;
import com.openelements.openmetrics.sites.SiteAccess;
import com.openelements.openmetrics.stats.InstallationStatus.Received;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code GET /api/v1/sites/{site_id}/installation} ({@link InstallationApi}): whether the site sends events. Viewers
 * and above may read it.
 */
@RestController
@OnlyInRoles(Role.APP)
class InstallationController implements InstallationApi {

    private final UserProfiles userProfiles;

    private final SiteAccess siteAccess;

    private final InstallationStatus status;

    InstallationController(final UserProfiles userProfiles, final SiteAccess siteAccess, final InstallationStatus status) {
        this.userProfiles = Objects.requireNonNull(userProfiles, "userProfiles must not be null");
        this.siteAccess = Objects.requireNonNull(siteAccess, "siteAccess must not be null");
        this.status = Objects.requireNonNull(status, "status must not be null");
    }

    @Override
    public ResponseEntity<Installation> getInstallation(final UUID siteId) {
        siteAccess.readable(userProfiles.current().id(), siteId);
        final Instant checkedAt = Instant.now();
        return ResponseEntity.ok(installation(status.of(siteId), checkedAt));
    }

    /** The contract's status for what arrived. */
    static Installation installation(final Received received, final Instant checkedAt) {
        final StatusEnum state = received.total() == 0 ? StatusEnum.WAITING_FOR_EVENTS
                : received.lastDay() > 0 ? StatusEnum.RECEIVING : StatusEnum.NO_RECENT_EVENTS;
        return new Installation(state, utc(received.firstEventAt()), utc(received.lastEventAt()),
                Math.toIntExact(Math.min(received.lastDay(), Integer.MAX_VALUE)), checkedAt.atOffset(ZoneOffset.UTC));
    }

    private static @Nullable OffsetDateTime utc(final @Nullable Instant instant) {
        return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
    }
}
