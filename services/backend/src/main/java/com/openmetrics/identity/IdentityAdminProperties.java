package com.openmetrics.identity;

import java.net.URI;
import java.time.Duration;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Admin access to the identity provider, bound from {@code openmetrics.identity.admin} (environment variables
 * {@code OPENMETRICS_IDENTITY_ADMIN_TOKEN}, ...). Without a token the backend does not call the provider's admin API,
 * and invited people sign up themselves (docs/identity.md).
 *
 * @param url the provider's API address; Zitadel serves it at the issuer, which is used when this is not set
 * @param token a personal access token of a Zitadel service user that may search and create users
 *     ({@code Org User Manager}); never logged
 * @param organizationId the Zitadel organization new accounts are created in
 * @param inviteUrlTemplate the link of Zitadel's invite email, with {@code {{.UserID}}}, {@code {{.Code}}} and
 *     {@code {{.OrgID}}} placeholders, or {@code null} for Zitadel's login page
 * @param timeout how long a call to the provider may take
 */
@ConfigurationProperties("openmetrics.identity.admin")
public record IdentityAdminProperties(
        @Nullable URI url,
        @Nullable String token,
        @Nullable String organizationId,
        @Nullable String inviteUrlTemplate,
        @DefaultValue("10s") Duration timeout) {

    /**
     * Creates the settings; blank values count as unset.
     *
     * @param url the API address, or {@code null} for the issuer
     * @param token the access token, or {@code null} for no admin access
     * @param organizationId the organization of new accounts, or {@code null}
     * @param inviteUrlTemplate the invite link template, or {@code null}
     * @param timeout the time limit of a call
     */
    public IdentityAdminProperties {
        Objects.requireNonNull(timeout, "timeout must not be null");
        token = token == null || token.isBlank() ? null : token.strip();
        organizationId = organizationId == null || organizationId.isBlank() ? null : organizationId.strip();
        inviteUrlTemplate = inviteUrlTemplate == null || inviteUrlTemplate.isBlank() ? null : inviteUrlTemplate.strip();
    }

    /**
     * Returns whether the admin API may be called.
     *
     * @return {@code true} if a token and an organization are set
     */
    public boolean enabled() {
        return token != null && organizationId != null;
    }

    @Override
    public String toString() {
        return "IdentityAdminProperties[url=" + url + ", token=" + (token == null ? null : "***")
                + ", organizationId=" + organizationId + ", inviteUrlTemplate=" + inviteUrlTemplate
                + ", timeout=" + timeout + "]";
    }
}
