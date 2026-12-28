package com.openmetrics.admin;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings of the Admin API, bound from {@code openmetrics.admin} ({@code OPENMETRICS_ADMIN_...}).
 *
 * @param port the port the Admin API is served on, which the public reverse proxy must not route; 0 for a random one
 *        (tests)
 * @param auditRetention how long an {@code admin_audit} row is kept
 * @param auditCleanupInterval how often older rows are deleted
 * @param identity the staff identity provider
 * @param rateLimitPerMinute how many requests one staff member may send a minute, per process
 */
@ConfigurationProperties("openmetrics.admin")
record AdminProperties(
        @DefaultValue("8090") int port,
        @DefaultValue("400d") Duration auditRetention,
        @DefaultValue("6h") Duration auditCleanupInterval,
        @DefaultValue Identity identity,
        @DefaultValue("120") int rateLimitPerMinute) {

    AdminProperties {
        Objects.requireNonNull(auditRetention, "auditRetention must not be null");
        Objects.requireNonNull(auditCleanupInterval, "auditCleanupInterval must not be null");
        Objects.requireNonNull(identity, "identity must not be null");
        if (port < 0 || port > 65_535) {
            throw new IllegalArgumentException("openmetrics.admin.port must be a port number, or 0 for a random one");
        }
        if (rateLimitPerMinute < 1) {
            throw new IllegalArgumentException("openmetrics.admin.rate-limit-per-minute must be at least 1");
        }
        if (auditRetention.isNegative() || auditRetention.isZero()) {
            throw new IllegalArgumentException("openmetrics.admin.audit-retention must be positive");
        }
    }

    /**
     * The staff identity provider: a separate OIDC client (and project) whose access tokens the Admin API accepts.
     *
     * @param issuer the issuer of the tokens
     * @param audience the audience they must name (the staff project's ID); without it every token is refused
     * @param jwkSetUri where the signing keys are, if not found by discovery from the issuer
     * @param rolesClaim the claim with the staff member's roles: a list of names, or an object whose keys are the
     *        names (Zitadel's project roles)
     * @param mfaMethods the authentication methods ({@code amr}) that count as a second factor; a token needs one
     */
    record Identity(
            @DefaultValue("http://localhost:8081") URI issuer,
            @Nullable String audience,
            @Nullable URI jwkSetUri,
            @DefaultValue("urn:zitadel:iam:org:project:roles") String rolesClaim,
            @DefaultValue({"mfa", "otp", "u2f", "hwk", "user"}) List<String> mfaMethods) {

        Identity {
            Objects.requireNonNull(issuer, "issuer must not be null");
            Objects.requireNonNull(rolesClaim, "rolesClaim must not be null");
            mfaMethods = List.copyOf(Objects.requireNonNull(mfaMethods, "mfaMethods must not be null"));
            if (audience != null && audience.isBlank()) {
                audience = null;
            }
        }
    }
}
