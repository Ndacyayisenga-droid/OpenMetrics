package com.openelements.openmetrics.identity;

import java.net.URI;
import java.time.Duration;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The identity provider the backend trusts, bound from {@code openmetrics.identity} (environment variables
 * {@code OPENMETRICS_IDENTITY_ISSUER}, {@code ..._AUDIENCE}, ...). See docs/identity.md.
 *
 * @param issuer the OIDC issuer; access tokens must carry it as {@code iss}, and its discovery document
 *     provides the signing keys unless {@code jwkSetUri} is set
 * @param audience the value that must be in the access token's {@code aud}: the ID of the Zitadel project.
 *     Without it every token is refused (fail closed), and the backend logs a warning on startup
 * @param jwkSetUri where to fetch the signing keys, if not from the issuer's discovery document; for
 *     deployments that reach the provider under another address than the issuer
 * @param userinfoUri the OIDC userinfo endpoint, from which the profile (email, name, locale) is read
 * @param accountManagementUrl the provider's account page, returned as {@code account_management_url}
 * @param profileRefreshInterval how long a stored profile is used before it is read from the provider again
 */
@ConfigurationProperties("openmetrics.identity")
public record IdentityProperties(
        URI issuer,
        @Nullable String audience,
        @Nullable URI jwkSetUri,
        URI userinfoUri,
        URI accountManagementUrl,
        @DefaultValue("1h") Duration profileRefreshInterval) {

    /**
     * Creates the settings.
     *
     * @param issuer the OIDC issuer
     * @param audience the required audience, or {@code null} to refuse every token
     * @param jwkSetUri the signing keys' location, or {@code null} to use the issuer's discovery document
     * @param userinfoUri the userinfo endpoint
     * @param accountManagementUrl the provider's account page
     * @param profileRefreshInterval how long a stored profile is used
     */
    public IdentityProperties {
        Objects.requireNonNull(issuer, "issuer must not be null");
        Objects.requireNonNull(userinfoUri, "userinfoUri must not be null");
        Objects.requireNonNull(accountManagementUrl, "accountManagementUrl must not be null");
        Objects.requireNonNull(profileRefreshInterval, "profileRefreshInterval must not be null");
        if (audience != null && audience.isBlank()) {
            audience = null;
        }
    }
}
