package com.openmetrics.admin;

import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/**
 * A staff member, from an access token of the staff identity provider.
 *
 * @param subject the token's subject
 * @param email the email address, or null if the token has none
 * @param name the name, or null
 * @param roles the staff roles
 * @param secondFactor whether the staff member signed in with a second factor
 */
record Staff(String subject, @Nullable String email, @Nullable String name, Set<StaffRole> roles,
        boolean secondFactor) {

    Staff {
        Objects.requireNonNull(subject, "subject must not be null");
        roles = roles.isEmpty() ? Set.of() : Set.copyOf(EnumSet.copyOf(roles));
    }

    /**
     * The staff member of a token.
     *
     * @param token the access token
     * @param identity the staff identity provider's settings: the roles claim and the methods that count as a second
     *        factor
     */
    static Staff of(final Jwt token, final AdminProperties.Identity identity) {
        final Set<StaffRole> roles = EnumSet.noneOf(StaffRole.class);
        final Object claim = token.getClaims().get(identity.rolesClaim());
        final Collection<?> names = claim instanceof Map<?, ?> map ? map.keySet()
                : claim instanceof Collection<?> list ? list : List.of();
        for (final Object name : names) {
            if (name instanceof String value) {
                StaffRole.of(value).ifPresent(roles::add);
            }
        }
        final List<String> methods = token.getClaimAsStringList("amr");
        final boolean secondFactor = methods != null && methods.stream().anyMatch(identity.mfaMethods()::contains);
        final String email = token.getClaimAsString("email");
        return new Staff(token.getSubject(), email, token.getClaimAsString("name"), roles, secondFactor);
    }

    /**
     * The staff member of the current request, if it carries a staff token.
     *
     * @param identity the staff identity provider's settings
     */
    static Optional<Staff> current(final AdminProperties.Identity identity) {
        final Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication instanceof JwtAuthenticationToken token
                ? Optional.of(of(token.getToken(), identity)) : Optional.empty();
    }

    /** Whether one of the roles allows what {@code needed} allows. */
    boolean has(final StaffRole needed) {
        return roles.stream().anyMatch(role -> role.includes(needed));
    }

    /**
     * The staff member's ID in customers' audit logs, which take a UUID: derived from the subject (name-based, so the
     * same staff member always has the same ID) without showing it.
     */
    UUID actorId() {
        return UUID.nameUUIDFromBytes(("staff:" + subject).getBytes(StandardCharsets.UTF_8));
    }

    /** How the staff member is named in records: the email address, else the subject. */
    String label() {
        return email != null && !email.isBlank() ? email : subject;
    }
}
