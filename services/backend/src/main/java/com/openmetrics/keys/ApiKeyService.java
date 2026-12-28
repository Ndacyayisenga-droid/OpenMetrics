package com.openmetrics.keys;

import com.openmetrics.FieldError;
import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.ValidationFailedException;
import com.openmetrics.audit.Actor;
import com.openmetrics.audit.AuditLog;
import com.openmetrics.audit.Target;
import com.openmetrics.keys.ApiKeyRepository.StoredApiKey;
import com.openmetrics.organizations.Authorization;
import com.openmetrics.organizations.OrganizationRole;
import com.openmetrics.plans.Entitlements;
import com.openmetrics.plans.Feature;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Lists, creates, rotates and revokes an organization's secret API keys (docs/ARCHITECTURE.md feature D7). Every
 * member may list the keys; owners and admins change them. Changes are recorded in the audit log, never with the
 * secret.
 */
@Service
@OnlyInRoles(Role.APP)
class ApiKeyService {

    /** {@code ApiKeyList}'s limit (contracts/openapi.yaml): no plan allows more keys that are not revoked. */
    static final int MAX_KEYS = 50;

    /**
     * A key with its secret, which exists only in this response.
     *
     * @param key the key
     * @param secret its secret
     */
    record KeyWithSecret(StoredApiKey key, String secret) {

        @Override
        public String toString() {
            return "KeyWithSecret[key=" + key + ", secret=***]";
        }
    }

    private final ApiKeyRepository keys;

    private final Authorization authorization;

    private final AuditLog auditLog;

    private final Entitlements entitlements;

    ApiKeyService(final ApiKeyRepository keys, final Authorization authorization, final AuditLog auditLog,
            final Entitlements entitlements) {
        this.entitlements = Objects.requireNonNull(entitlements, "entitlements must not be null");
        this.keys = Objects.requireNonNull(keys, "keys must not be null");
        this.authorization = Objects.requireNonNull(authorization, "authorization must not be null");
        this.auditLog = Objects.requireNonNull(auditLog, "auditLog must not be null");
    }

    /**
     * Returns the organization's keys that are not revoked, newest first.
     *
     * @param userId the user
     * @param organizationId the organization
     * @return the keys
     */
    List<StoredApiKey> list(final UUID userId, final UUID organizationId) {
        authorization.authorize(userId, organizationId, OrganizationRole::canReadSite);
        return keys.list(organizationId);
    }

    /**
     * Creates a key.
     *
     * @param userId the user, an owner or admin
     * @param organizationId the organization
     * @param name what the key is for; stripped, not blank
     * @param scopes what it may do; at least one
     * @return the key and its secret
     * @throws ApiKeyConflictException if the organization has as many keys as its plan allows
     *     ({@link Feature#API_KEYS}, at most {@value #MAX_KEYS})
     */
    @Transactional
    KeyWithSecret create(final UUID userId, final UUID organizationId, final String name,
            final Set<ApiKeyScope> scopes) {
        authorization.authorize(userId, organizationId, OrganizationRole::canManageSite);
        final String stripped = Objects.requireNonNull(name, "name must not be null").strip();
        if (stripped.isEmpty()) {
            throw new ValidationFailedException(new FieldError("/name", FieldError.INVALID_FORMAT, "Must not be blank."));
        }
        if (scopes.isEmpty()) {
            throw new ValidationFailedException(new FieldError("/scopes", FieldError.INVALID_FORMAT,
                    "Must name at least one scope."));
        }
        keys.lockOrganization(organizationId);
        final long limit = entitlements.allowance(organizationId, Feature.API_KEYS).limit(MAX_KEYS);
        if (keys.list(organizationId).size() >= limit) {
            throw new ApiKeyConflictException(limit == 0 ? "Your plan does not include API keys."
                    : "Your plan allows at most " + limit + " API keys. Revoke one that is no longer used.");
        }
        final String secret = ApiKeySecrets.newSecret();
        final StoredApiKey key = keys.insert(organizationId, stripped, scopes, ApiKeySecrets.prefix(secret),
                ApiKeySecrets.hash(secret));
        auditLog.record(Actor.user(userId), "api_key.created", Target.of(organizationId, "api_key", key.id()),
                Map.of("prefix", key.prefix(), "scopes", scopes(key.scopes())));
        return new KeyWithSecret(key, secret);
    }

    /**
     * Replaces a key's secret.
     *
     * @param userId the user, an owner or admin
     * @param organizationId the organization
     * @param keyId the key
     * @param graceHours hours the current secret keeps working, 0 to 168
     * @return the key and its new secret
     * @throws ApiKeyNotFoundException if the organization has no such key that is not revoked
     */
    @Transactional
    KeyWithSecret rotate(final UUID userId, final UUID organizationId, final UUID keyId, final int graceHours) {
        authorization.authorize(userId, organizationId, OrganizationRole::canManageSite);
        final String secret = ApiKeySecrets.newSecret();
        final StoredApiKey key = keys.rotate(organizationId, keyId, ApiKeySecrets.prefix(secret),
                ApiKeySecrets.hash(secret), graceHours).orElseThrow(ApiKeyNotFoundException::new);
        auditLog.record(Actor.user(userId), "api_key.rotated", Target.of(organizationId, "api_key", key.id()),
                Map.of("prefix", key.prefix(), "previous_key_grace_hours", Integer.toString(graceHours)));
        return new KeyWithSecret(key, secret);
    }

    /**
     * Revokes a key.
     *
     * @param userId the user, an owner or admin
     * @param organizationId the organization
     * @param keyId the key
     * @throws ApiKeyNotFoundException if the organization has no such key that is not revoked
     */
    @Transactional
    void revoke(final UUID userId, final UUID organizationId, final UUID keyId) {
        authorization.authorize(userId, organizationId, OrganizationRole::canManageSite);
        final String prefix = keys.revoke(organizationId, keyId).orElseThrow(ApiKeyNotFoundException::new);
        auditLog.record(Actor.user(userId), "api_key.revoked", Target.of(organizationId, "api_key", keyId),
                Map.of("prefix", prefix));
    }

    private static String scopes(final Set<ApiKeyScope> scopes) {
        return scopes.stream().map(ApiKeyScope::value).sorted().collect(Collectors.joining(" "));
    }
}
