package com.openmetrics.admin;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

/** {@link Staff} from a staff token: roles from a list or a Zitadel object, the second factor and the label. */
class StaffTests {

    private static final AdminProperties.Identity IDENTITY = new AdminProperties.Identity(
            URI.create("https://staff.test"), "staff", null, "roles", List.of("otp", "mfa"));

    @Test
    void shouldReadRolesFromTheKeysOfAnObjectAndIgnoreUnknownOnes() {
        // GIVEN
        final Jwt token = token(Map.of("roles", Map.of("admin", Map.of("1", "staff"), "billing", Map.of()),
                "amr", List.of("pwd", "otp"), "email", "grace@staff.test"));

        // WHEN
        final Staff staff = Staff.of(token, IDENTITY);

        // THEN
        assertThat(staff.roles()).as("roles").isEqualTo(Set.of(StaffRole.ADMIN));
        assertThat(staff.secondFactor()).as("second factor").isTrue();
        assertThat(staff.has(StaffRole.SUPPORT)).as("admin includes support").isTrue();
        assertThat(staff.label()).as("label").isEqualTo("grace@staff.test");
    }

    @Test
    void shouldReadRolesFromAListAndNeedAConfiguredSecondFactor() {
        // GIVEN: a password and a method that is not configured
        final Jwt token = token(Map.of("roles", List.of("SUPPORT"), "amr", List.of("pwd", "sms")));

        // WHEN
        final Staff staff = Staff.of(token, IDENTITY);

        // THEN
        assertThat(staff.roles()).as("roles").isEqualTo(Set.of(StaffRole.SUPPORT));
        assertThat(staff.has(StaffRole.ADMIN)).as("support does not include admin").isFalse();
        assertThat(staff.secondFactor()).as("second factor").isFalse();
        assertThat(staff.label()).as("label without an email").isEqualTo("staff-1");
    }

    @Test
    void shouldHaveNoRolesAndNoSecondFactorWithoutTheClaims() {
        // WHEN
        final Staff staff = Staff.of(token(Map.of("roles", "admin")), IDENTITY);

        // THEN
        assertThat(staff.roles()).as("roles").isEmpty();
        assertThat(staff.secondFactor()).as("second factor").isFalse();
    }

    private static Jwt token(final Map<String, Object> claims) {
        final Jwt.Builder builder = Jwt.withTokenValue("token").header("alg", "RS256").subject("staff-1")
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60));
        claims.forEach(builder::claim);
        return builder.build();
    }
}
