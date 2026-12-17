package com.openmetrics.stats;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.api.InstallationApi;
import com.openmetrics.api.model.Installation;
import com.openmetrics.api.model.Installation.StatusEnum;
import com.openmetrics.identity.UserProfiles;
import com.openmetrics.sites.SiteAccess;
import com.openmetrics.sites.FirstEvents;
import com.openmetrics.stats.InstallationStatus.Received;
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
 * and above may read it. The first event's time is the one recorded for the activation measures ({@link FirstEvents}),
 * which outlives the events' retention; until ingest has recorded it (within seconds), the earliest stored event's.
 */
@RestController
@OnlyInRoles(Role.APP)
class InstallationController implements InstallationApi {

    private final UserProfiles userProfiles;

    private final SiteAccess siteAccess;

    private final InstallationStatus status;

    private final FirstEvents firstEvents;

    InstallationController(final UserProfiles userProfiles, final SiteAccess siteAccess, final InstallationStatus status,
            final FirstEvents firstEvents) {
        this.userProfiles = Objects.requireNonNull(userProfiles, "userProfiles must not be null");
        this.siteAccess = Objects.requireNonNull(siteAccess, "siteAccess must not be null");
        this.status = Objects.requireNonNull(status, "status must not be null");
        this.firstEvents = Objects.requireNonNull(firstEvents, "firstEvents must not be null");
    }

    @Override
    public ResponseEntity<Installation> getInstallation(final UUID siteId) {
        siteAccess.readable(userProfiles.current().id(), siteId);
        final Instant checkedAt = Instant.now();
        return ResponseEntity.ok(installation(status.of(siteId), firstEvents.of(siteId).orElse(null), checkedAt));
    }

    /**
     * The contract's status for what arrived.
     *
     * @param received the stored events
     * @param firstEventAt the recorded first event, or null if none is recorded yet
     * @param checkedAt the time of the check
     */
    static Installation installation(final Received received, final @Nullable Instant firstEventAt,
            final Instant checkedAt) {
        final boolean anyEvent = received.total() > 0 || firstEventAt != null;
        final StatusEnum state = !anyEvent ? StatusEnum.WAITING_FOR_EVENTS
                : received.lastDay() > 0 ? StatusEnum.RECEIVING : StatusEnum.NO_RECENT_EVENTS;
        final @Nullable Instant first = firstEventAt != null ? firstEventAt : received.firstEventAt();
        return new Installation(state, utc(first), utc(received.lastEventAt()),
                Math.toIntExact(Math.min(received.lastDay(), Integer.MAX_VALUE)), checkedAt.atOffset(ZoneOffset.UTC));
    }

    private static @Nullable OffsetDateTime utc(final @Nullable Instant instant) {
        return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
    }
}
