package com.openelements.openmetrics.identity;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * The token checks of the resource server beyond issuer, signature and lifetime
 * ({@link IdentitySecurityConfiguration#audienceValidator}, {@link IdentitySecurityConfiguration#accessTokenValidator}).
 */
class TokenValidatorTests {

    private static Jwt token(final List<String> audience) {
        return builder(audience).build();
    }

    private static Jwt.Builder builder(final List<String> audience) {
        return Jwt.withTokenValue("token")
                .header("alg", "RS256")
                .subject("user")
                .audience(audience)
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(60));
    }

    @Test
    void shouldAcceptATokenWhoseAudienceContainsTheProject() {
        // GIVEN
        final OAuth2TokenValidator<Jwt> validator = IdentitySecurityConfiguration.audienceValidator("project");

        // WHEN / THEN
        assertThat(validator.validate(token(List.of("client", "project"))).hasErrors()).as("errors").isFalse();
    }

    @Test
    void shouldRefuseATokenForAnotherAudience() {
        // GIVEN
        final OAuth2TokenValidator<Jwt> validator = IdentitySecurityConfiguration.audienceValidator("project");

        // WHEN / THEN
        assertThat(validator.validate(token(List.of("other"))).hasErrors()).as("errors").isTrue();
    }

    @Test
    void shouldRefuseEveryTokenWhenNoAudienceIsConfigured() {
        // GIVEN
        final OAuth2TokenValidator<Jwt> validator = IdentitySecurityConfiguration.audienceValidator(null);

        // WHEN / THEN
        assertThat(validator.validate(token(List.of("project"))).hasErrors()).as("errors").isTrue();
    }

    @Test
    void shouldAcceptAnAccessToken() {
        // GIVEN
        final Jwt accessToken = builder(List.of("project")).claim("client_id", "client").build();

        // WHEN / THEN
        assertThat(IdentitySecurityConfiguration.accessTokenValidator().validate(accessToken).hasErrors())
                .as("errors").isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"azp", "at_hash", "c_hash", "nonce"})
    void shouldRefuseATokenWithAnIdTokenClaim(final String claim) {
        // GIVEN
        final Jwt idToken = builder(List.of("project")).claim(claim, "value").build();

        // WHEN / THEN
        assertThat(IdentitySecurityConfiguration.accessTokenValidator().validate(idToken).hasErrors())
                .as("errors for a token with %s", claim).isTrue();
    }
}
