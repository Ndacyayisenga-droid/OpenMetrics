package com.openmetrics.sites;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.api.TrackingKeysApi;
import com.openmetrics.api.model.DeletionRequest;
import com.openmetrics.api.model.Environment;
import com.openmetrics.api.model.EnvironmentCreate;
import com.openmetrics.api.model.EnvironmentList;
import com.openmetrics.api.model.EnvironmentUpdate;
import com.openmetrics.api.model.TrackingKey;
import com.openmetrics.api.model.TrackingKeyList;
import com.openmetrics.api.model.TrackingKeyPreviousKey;
import com.openmetrics.api.model.TrackingKeyRotate;
import com.openmetrics.identity.UserProfiles;
import com.openmetrics.sites.SiteRepository.StoredEnvironment;
import com.openmetrics.sites.SiteRepository.StoredTrackingKey;
import com.openmetrics.sites.trackingkeys.ValidationMode;
import java.net.URI;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Tracking keys endpoints of the contract ({@link TrackingKeysApi}): read a site's public tracking keys and
 * replace one, and add, list and change environments. The {@code Idempotency-Key} header is handled before the request gets here (identity module).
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
    public ResponseEntity<TrackingKey> createEnvironment(final UUID siteId, final EnvironmentCreate environmentCreate,
            final @Nullable String idempotencyKey) {
        return ResponseEntity.status(HttpStatus.CREATED).body(trackingKey(
                sites.addEnvironment(userProfiles.current().id(), siteId, environmentCreate.name())));
    }

    @Override
    public ResponseEntity<EnvironmentList> listEnvironments(final UUID siteId) {
        return ResponseEntity.ok(new EnvironmentList(sites.environments(userProfiles.current().id(), siteId).stream()
                .map(TrackingKeysController::environment).toList()));
    }

    @Override
    public ResponseEntity<Environment> updateEnvironment(final UUID siteId, final String environment,
            final EnvironmentUpdate environmentUpdate, final @Nullable String idempotencyKey) {
        return ResponseEntity.ok(environment(sites.updateEnvironment(userProfiles.current().id(), siteId, environment,
                ValidationMode.fromApiName(environmentUpdate.validationMode().getValue()))));
    }

    @Override
    public ResponseEntity<DeletionRequest> deleteEnvironment(final UUID siteId, final String environment,
            final @Nullable String idempotencyKey) {
        final com.openmetrics.privacy.DeletionRequest request =
                sites.deleteEnvironment(userProfiles.current().id(), siteId, environment);
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .location(URI.create("/api/v1/deletion-requests/" + request.id()))
                .body(request.toApi());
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

    private static Environment environment(final StoredEnvironment environment) {
        return new Environment(environment.name(),
                com.openmetrics.api.model.ValidationMode.fromValue(environment.validationMode().apiName()),
                environment.createdAt().atOffset(ZoneOffset.UTC));
    }

    private static TrackingKey trackingKey(final StoredTrackingKey key) {
        return new TrackingKey(key.environment(), key.key(), key.createdAt().atOffset(ZoneOffset.UTC),
                key.previousKey() == null ? null : new TrackingKeyPreviousKey(key.previousKey().key(),
                        key.previousKey().expiresAt().atOffset(ZoneOffset.UTC)));
    }
}
