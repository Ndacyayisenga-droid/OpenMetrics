package com.openmetrics.admin;

import com.github.benmanes.caffeine.cache.Ticker;
import com.openmetrics.OnlyInRoles;
import com.openmetrics.Problems;
import com.openmetrics.Role;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtDecoders;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.SupplierJwtDecoder;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import tools.jackson.databind.json.JsonMapper;

/**
 * Secures the Admin API ({@code /internal/admin/**}) as an OIDC resource server of the staff identity provider
 * (docs/ARCHITECTURE.md sections 10.1 and 15; contracts/admin-openapi.yaml).
 *
 * <p>Every call needs an access token of the staff identity provider ({@code openmetrics.admin.identity}): its
 * issuer, its audience, a valid lifetime and none of the claims of an ID token. Without one it gets {@code 401
 * unauthenticated}. A token also needs a second factor ({@code amr}, else {@code 403 mfa_required}) and a staff role
 * (else {@code 403 forbidden}); controllers check the role each operation needs. The decoder is not a bean, so the
 * customer API keeps the only {@link JwtDecoder} bean. There is no CSRF protection: the API sets no cookies and
 * accepts only bearer tokens, which a browser never adds on its own.
 *
 * <p>{@link AdminAuditFilter} records every call, including the refused ones. {@link StaffRateLimitFilter} then
 * refuses a staff member above {@code openmetrics.admin.rate-limit-per-minute} with {@code 429 rate_limited}.
 */
@Configuration(proxyBeanMethods = false)
@OnlyInRoles(Role.APP)
class AdminSecurityConfiguration {

    /** The authority of a token with a second factor. */
    static final String SECOND_FACTOR = "ADMIN_SECOND_FACTOR";

    /** The prefix of the authorities of staff roles. */
    static final String ROLE_PREFIX = "ADMIN_ROLE_";

    private static final Logger LOG = LoggerFactory.getLogger(AdminSecurityConfiguration.class);

    /** Claims that OpenID Connect Core defines for ID tokens only. */
    private static final List<String> ID_TOKEN_CLAIMS = List.of("azp", "at_hash", "c_hash", "nonce");

    @Bean
    @Order(0)
    SecurityFilterChain adminSecurityFilterChain(final HttpSecurity http, final AdminProperties properties,
            final AdminAudit audit, final JsonMapper jsonMapper) throws Exception {
        final AdminProperties.Identity identity = properties.identity();
        final AdminAuditFilter auditFilter = new AdminAuditFilter(audit, identity, jsonMapper);
        final AuthenticationEntryPoint unauthenticated = (request, response, exception) -> {
            final boolean tokenSent = exception instanceof InvalidBearerTokenException
                    || request.getHeader(HttpHeaders.AUTHORIZATION) != null;
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, tokenSent ? "Bearer error=\"invalid_token\"" : "Bearer");
            auditFilter.recordRefused(request, HttpStatus.UNAUTHORIZED.value());
            ProblemResponses.write(response, jsonMapper, Problems.of(HttpStatus.UNAUTHORIZED, "unauthenticated",
                    "Authentication required",
                    tokenSent ? "The access token is invalid or expired." : "The access token is missing."));
        };
        final AccessDeniedHandler forbidden = (request, response, exception) -> {
            final boolean secondFactor = Staff.current(identity).map(Staff::secondFactor).orElse(false);
            auditFilter.recordRefused(request, HttpStatus.FORBIDDEN.value());
            ProblemResponses.write(response, jsonMapper, secondFactor
                    ? Problems.of(HttpStatus.FORBIDDEN, "forbidden", "Not allowed",
                            "Your staff role does not allow this action.")
                    : Problems.of(HttpStatus.FORBIDDEN, "mfa_required", "Two-factor authentication required",
                            "Staff must sign in with a second factor."));
        };
        return http
                .securityMatcher(AdminServer.PATH + "**")
                .authorizeHttpRequests(requests -> requests.anyRequest().access(staffAccess()))
                // Bearer tokens only, no cookies: nothing for a cross-site request to ride on.
                .csrf(csrf -> csrf.ignoringRequestMatchers(AdminServer.PATH + "**"))
                .oauth2ResourceServer(resourceServer -> resourceServer
                        .jwt(jwt -> jwt
                                .decoder(decoder(identity))
                                .jwtAuthenticationConverter(token -> authentication(token, identity)))
                        .authenticationEntryPoint(unauthenticated)
                        .accessDeniedHandler(forbidden))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(unauthenticated)
                        .accessDeniedHandler(forbidden))
                .addFilterAfter(auditFilter, BearerTokenAuthenticationFilter.class)
                .addFilterAfter(new StaffRateLimitFilter(new StaffRateLimiter(properties.rateLimitPerMinute(),
                        Ticker.systemTicker()), identity, jsonMapper), AdminAuditFilter.class)
                .sessionManagement(sessions -> sessions.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .build();
    }

    /**
     * Allows a staff token with a second factor and a staff role; an anonymous caller is unauthenticated, so the entry
     * point answers it.
     */
    static AuthorizationManager<RequestAuthorizationContext> staffAccess() {
        return (final Supplier<? extends @Nullable Authentication> supplier, final RequestAuthorizationContext context)
                -> {
            final Authentication authentication = supplier.get();
            final boolean allowed = authentication instanceof JwtAuthenticationToken
                    && authentication.getAuthorities().stream()
                            .anyMatch(authority -> SECOND_FACTOR.equals(authority.getAuthority()))
                    && authentication.getAuthorities().stream()
                            .anyMatch(authority -> authority.getAuthority().startsWith(ROLE_PREFIX));
            return new AuthorizationDecision(allowed);
        };
    }

    /** The authentication of a staff token: its second factor and staff roles as authorities. */
    static JwtAuthenticationToken authentication(final Jwt token, final AdminProperties.Identity identity) {
        final Staff staff = Staff.of(token, identity);
        final List<SimpleGrantedAuthority> authorities = new ArrayList<>();
        if (staff.secondFactor()) {
            authorities.add(new SimpleGrantedAuthority(SECOND_FACTOR));
        }
        staff.roles().forEach(role -> authorities.add(new SimpleGrantedAuthority(ROLE_PREFIX + role.name())));
        return new JwtAuthenticationToken(token, authorities, staff.subject());
    }

    /** The decoder of staff tokens; the signing keys are fetched on the first call. */
    static JwtDecoder decoder(final AdminProperties.Identity identity) {
        if (identity.audience() == null) {
            LOG.warn("openmetrics.admin.identity.audience is not set: the Admin API refuses every token. "
                    + "Set it to the staff project's ID (docs/admin.md).");
        }
        final String issuer = identity.issuer().toString();
        final OAuth2TokenValidator<Jwt> validator = new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(issuer), audienceValidator(identity.audience()),
                accessTokenValidator());
        return new SupplierJwtDecoder(() -> {
            final NimbusJwtDecoder decoder = identity.jwkSetUri() != null
                    ? NimbusJwtDecoder.withJwkSetUri(identity.jwkSetUri().toString()).build()
                    : JwtDecoders.fromIssuerLocation(issuer);
            decoder.setJwtValidator(validator);
            return decoder;
        });
    }

    /** Accepts a token only if its {@code aud} contains the audience; refuses every token when there is none. */
    static OAuth2TokenValidator<Jwt> audienceValidator(final @Nullable String audience) {
        final OAuth2Error error =
                new OAuth2Error("invalid_token", "The token is not intended for the Admin API.", null);
        return token -> audience != null && token.getAudience() != null && token.getAudience().contains(audience)
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(error);
    }

    /** Refuses ID tokens, recognized by the claims OpenID Connect defines for them alone. */
    static OAuth2TokenValidator<Jwt> accessTokenValidator() {
        final OAuth2Error error = new OAuth2Error("invalid_token", "The token is not an access token.", null);
        return token -> ID_TOKEN_CLAIMS.stream().anyMatch(token::hasClaim)
                ? OAuth2TokenValidatorResult.failure(error)
                : OAuth2TokenValidatorResult.success();
    }
}
