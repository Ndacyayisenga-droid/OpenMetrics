package com.openelements.openmetrics.identity;

import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Published when a user's profile is created, on the user's first request after signing up. Delivered
 * synchronously inside the transaction that creates the profile: a listener's changes are committed with the
 * profile, and a listener that fails rolls the profile back.
 *
 * @param userId the new user's ID
 * @param email the email address
 * @param displayName the display name, or {@code null} if the identity provider has none
 */
public record UserProfileCreated(UUID userId, String email, @Nullable String displayName) {

    /**
     * Creates the event.
     *
     * @param userId the user's ID
     * @param email the email address
     * @param displayName the display name, or {@code null}
     */
    public UserProfileCreated {
        Objects.requireNonNull(userId, "userId must not be null");
        Objects.requireNonNull(email, "email must not be null");
    }
}
