package com.openelements.openmetrics.identity;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * The application profile of a signed-in user (PostgreSQL {@code users}), mapped from the identity provider's
 * issuer and subject. Holds no credentials: passwords, passkeys and MFA belong to the identity provider.
 *
 * @param id the user's ID in Open Metrics
 * @param email the email address, cached from the identity provider
 * @param displayName the display name, cached from the identity provider, or {@code null} if it has none
 * @param locale the BCP 47 language tag of the dashboard language
 * @param createdAt when the profile was created (the first request after sign-up)
 */
public record UserProfile(UUID id, String email, @Nullable String displayName, String locale, Instant createdAt) {

    /**
     * Creates a profile.
     *
     * @param id the user's ID
     * @param email the email address
     * @param displayName the display name, or {@code null}
     * @param locale the language tag
     * @param createdAt when the profile was created
     */
    public UserProfile {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(email, "email must not be null");
        Objects.requireNonNull(locale, "locale must not be null");
        Objects.requireNonNull(createdAt, "createdAt must not be null");
    }
}
