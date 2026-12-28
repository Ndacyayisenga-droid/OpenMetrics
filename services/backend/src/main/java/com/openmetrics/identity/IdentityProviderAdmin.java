package com.openmetrics.identity;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * The identity provider's admin operations (docs/ARCHITECTURE.md section 5.6): what only the provider can do, behind
 * one interface so the provider stays replaceable. Without admin credentials ({@code openmetrics.identity.admin}),
 * people create their account themselves on the provider's sign-up page.
 */
public interface IdentityProviderAdmin {

    /**
     * Makes sure an invited address can sign in: if the provider has no account with it, creates one and lets the
     * provider email the person how to set it up.
     *
     * @param email the invited address, lowercased
     * @return what the person must do to sign in
     * @throws RuntimeException mapped to {@code 503 service_unavailable} if the provider cannot be reached
     */
    InviteeAccount prepareInvitee(String email);

    /**
     * Returns whether the user has a second factor set up: an authenticator app, a security key, a passkey, or a
     * one-time code by text message or email.
     *
     * @param subject the user's ID at the provider (the access token's subject)
     * @return the answer, or {@link SecondFactor#UNKNOWN} if the provider is not asked
     * @throws IdentityProviderUnavailableException if the provider cannot be reached
     */
    SecondFactor secondFactor(String subject);

    /**
     * Returns whether {@link #sessions} and {@link #endSession} can be called.
     *
     * @return {@code true} if the provider's admin API may be called
     */
    boolean managesSessions();

    /**
     * Returns the user's sessions, most recently used first.
     *
     * @param subject the user's ID at the provider
     * @return at most 100 sessions
     * @throws IdentityProviderUnavailableException if the provider cannot be reached or is not asked
     */
    List<IdentitySession> sessions(String subject);

    /**
     * Ends a session; ending one that is gone already succeeds.
     *
     * @param sessionId the session
     * @throws IdentityProviderUnavailableException if the provider cannot be reached or is not asked
     */
    void endSession(String sessionId);

    /** Whether a user has a second factor set up. */
    enum SecondFactor {

        /** The user has one. */
        SET_UP,

        /** The user has none. */
        MISSING,

        /** The provider is not asked, because no admin access is configured. */
        UNKNOWN
    }

    /**
     * A session at the identity provider: a browser in which the user signed in.
     *
     * @param id the provider's session ID
     * @param device the browser's user agent, or {@code null}
     * @param createdAt when the user signed in
     * @param lastUsedAt when the session last changed
     */
    record IdentitySession(String id, @Nullable String device, Instant createdAt, Instant lastUsedAt) {

        /**
         * Creates a session.
         *
         * @param id the provider's session ID
         * @param device the browser's user agent, or {@code null}
         * @param createdAt when the user signed in
         * @param lastUsedAt when the session last changed
         */
        public IdentitySession {
            Objects.requireNonNull(id, "id must not be null");
            Objects.requireNonNull(createdAt, "createdAt must not be null");
            Objects.requireNonNull(lastUsedAt, "lastUsedAt must not be null");
        }
    }

    /** What an invited person must do to sign in. */
    enum InviteeAccount {

        /** The provider has an account with the address: the person signs in. */
        EXISTS,

        /** The provider created an account and emailed the person how to set it up. */
        CREATED,

        /** The provider is not asked: the person signs in, or signs up on the provider's page. */
        SELF_SERVICE
    }
}
