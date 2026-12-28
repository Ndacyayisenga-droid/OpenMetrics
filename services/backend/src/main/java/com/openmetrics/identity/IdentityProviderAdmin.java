package com.openmetrics.identity;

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
