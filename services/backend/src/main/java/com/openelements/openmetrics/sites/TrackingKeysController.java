package com.openelements.openmetrics.sites;

import com.openelements.openmetrics.OnlyInRoles;
import com.openelements.openmetrics.Role;
import com.openelements.openmetrics.api.TrackingKeysApi;
import com.openelements.openmetrics.api.model.TrackingKey;
import com.openelements.openmetrics.api.model.TrackingKeyList;
import com.openelements.openmetrics.api.model.TrackingKeyPreviousKey;
import com.openelements.openmetrics.api.model.TrackingKeyRotate;
import com.openelements.openmetrics.identity.UserProfiles;
import com.openelements.openmetrics.sites.SiteRepository.StoredTrackingKey;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Tracking keys endpoints of the contract ({@link TrackingKeysApi}): read a site's public tracking keys and
 * replace one. The {@code Idempotency-Key} header is handled before the request gets here (identity module).
 */
@RestController
@OnlyInRoles(Role.APP)
class TrackingKeysController implements TrackingKeysApi {

    /** {@code previous_key_grace_hours} when the request has no body (contracts/openapi.yaml). */
    private static final int DEFAULT_GRACE_HOURS = 24;

    private final UserProfiles userProfiles;

    private final SiteService sites;

    TrackingKeysController(final UserProfiles userProfiles, final SiteService sites) {
        this.userProfiles = Objects.requireNonNull(userProfiles, "userProfiles must not be null");
        this.sites = Objects.requireNonNull(sites, "sites must not be null");
    }

    @Override
    public ResponseEntity<TrackingKeyList> listTrackingKeys(final UUID siteId) {
        return ResponseEntity.ok(new TrackingKeyList(sites.trackingKeys(userProfiles.current().id(), siteId).stream()
                .map(TrackingKeysController::trackingKey).toList()));
    }

    @Override
    public ResponseEntity<TrackingKey> rotateTrackingKey(final UUID siteId, final String environment,
            final @Nullable String idempotencyKey, final @Nullable TrackingKeyRotate trackingKeyRotate) {
        final int graceHours = trackingKeyRotate == null || trackingKeyRotate.previousKeyGraceHours() == null
                ? DEFAULT_GRACE_HOURS
                : trackingKeyRotate.previousKeyGraceHours();
        return ResponseEntity.ok(trackingKey(
                sites.rotateTrackingKey(userProfiles.current().id(), siteId, environment, graceHours)));
    }

    private static TrackingKey trackingKey(final StoredTrackingKey key) {
        return new TrackingKey(key.environment(), key.key(), key.createdAt().atOffset(ZoneOffset.UTC),
                key.previousKey() == null ? null : new TrackingKeyPreviousKey(key.previousKey().key(),
                        key.previousKey().expiresAt().atOffset(ZoneOffset.UTC)));
    }
}
