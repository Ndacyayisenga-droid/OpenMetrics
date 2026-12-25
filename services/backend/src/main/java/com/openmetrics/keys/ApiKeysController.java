package com.openmetrics.keys;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.api.ApiKeysApi;
import com.openmetrics.api.model.ApiKey;
import com.openmetrics.api.model.ApiKeyCreate;
import com.openmetrics.api.model.ApiKeyList;
import com.openmetrics.api.model.ApiKeyRotate;
import com.openmetrics.api.model.ApiKeySecret;
import com.openmetrics.identity.UserProfiles;
import com.openmetrics.keys.ApiKeyRepository.StoredApiKey;
import com.openmetrics.keys.ApiKeyService.KeyWithSecret;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/**
 * The API keys endpoints of the contract ({@link ApiKeysApi}): list, create, rotate and revoke an organization's
 * secret API keys. Responses with a secret are marked {@code Cache-Control: no-store}.
 */
@RestController
@OnlyInRoles(Role.APP)
class ApiKeysController implements ApiKeysApi {

    /** {@code previous_key_grace_hours} when the request has no body (contracts/openapi.yaml). */
    private static final int DEFAULT_GRACE_HOURS = 24;

    private final UserProfiles userProfiles;

    private final ApiKeyService keys;

    ApiKeysController(final UserProfiles userProfiles, final ApiKeyService keys) {
        this.userProfiles = Objects.requireNonNull(userProfiles, "userProfiles must not be null");
        this.keys = Objects.requireNonNull(keys, "keys must not be null");
    }

    @Override
    public ResponseEntity<ApiKeyList> listApiKeys(final UUID organizationId) {
        return ResponseEntity.ok(new ApiKeyList(keys.list(userProfiles.current().id(), organizationId).stream()
                .map(ApiKeysController::apiKey).toList()));
    }

    @Override
    public ResponseEntity<ApiKeySecret> createApiKey(final UUID organizationId, final ApiKeyCreate apiKeyCreate) {
        final Set<ApiKeyScope> scopes = EnumSet.noneOf(ApiKeyScope.class);
        apiKeyCreate.scopes().forEach(scope -> scopes.add(ApiKeyScope.of(scope.getValue()).orElseThrow()));
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(secret(keys.create(userProfiles.current().id(), organizationId, apiKeyCreate.name(), scopes)));
    }

    @Override
    public ResponseEntity<ApiKeySecret> rotateApiKey(final UUID organizationId, final UUID apiKeyId,
            final @Nullable ApiKeyRotate apiKeyRotate) {
        final int graceHours = apiKeyRotate == null || apiKeyRotate.previousKeyGraceHours() == null
                ? DEFAULT_GRACE_HOURS
                : apiKeyRotate.previousKeyGraceHours();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(secret(keys.rotate(userProfiles.current().id(), organizationId, apiKeyId, graceHours)));
    }

    @Override
    public ResponseEntity<Void> revokeApiKey(final UUID organizationId, final UUID apiKeyId,
            final @Nullable String idempotencyKey) {
        keys.revoke(userProfiles.current().id(), organizationId, apiKeyId);
        return ResponseEntity.noContent().build();
    }

    private static ApiKeySecret secret(final KeyWithSecret created) {
        return new ApiKeySecret(apiKey(created.key()), created.secret());
    }

    private static ApiKey apiKey(final StoredApiKey key) {
        return new ApiKey(key.id(), key.name(), key.prefix(), key.scopes().stream()
                .sorted()
                .map(scope -> com.openmetrics.api.model.ApiKeyScope.fromValue(scope.value()))
                .collect(Collectors.toCollection(LinkedHashSet::new)),
                utc(key.createdAt()), nullableUtc(key.lastUsedAt()), nullableUtc(key.previousKeyExpiresAt()));
    }

    private static OffsetDateTime utc(final Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }

    private static @Nullable OffsetDateTime nullableUtc(final @Nullable Instant instant) {
        return instant == null ? null : utc(instant);
    }
}
