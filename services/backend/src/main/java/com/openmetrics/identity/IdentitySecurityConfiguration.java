package com.openmetrics.identity;

import com.openmetrics.Problems;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.config.http.SessionCreationPolicy;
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
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.csrf.CsrfException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Secures the Management and Stats APIs ({@code /api/**}) as an OIDC resource server (ADR 010,
 * docs/ARCHITECTURE.md sections 5.6 and 15.1).
 *
 * <p>Every request needs a valid access token: a JWT signed by the identity provider, with the
 * configured issuer, the configured audience (the Zitadel project ID), a valid lifetime and none of the
 * claims of an ID token. Anything
 * else, including a public tracking key sent as a bearer token, is answered with {@code 401} and the
 * reason code {@code unauthenticated}. The signing keys are fetched on the first request, so the
 * backend starts even while the identity provider is unreachable.
 *
 * <p>The exception are the public operations under {@link #PUBLIC_API} (role {@code anyone} in the contract): the
 * links of emails, for people who may have no account, authorized by the token they carry. They need no access token
 * and no CSRF protection: the API sets no cookies, so a forged request has nothing to use.
 */
@Configuration(proxyBeanMethods = false)
class IdentitySecurityConfiguration {

    private static final Logger LOG = LoggerFactory.getLogger(IdentitySecurityConfiguration.class);

    /** Claims that OpenID Connect Core defines for ID tokens only. */
    private static final List<String> ID_TOKEN_CLAIMS = List.of("azp", "at_hash", "c_hash", "nonce");

    /** The paths of the public operations, which need no sign-in (contracts/scripts/validate.mjs). */
    static final String PUBLIC_API = "/api/v1/public/";

    @Bean
    @Order(1)
    SecurityFilterChain apiSecurityFilterChain(final HttpSecurity http, final JwtDecoder jwtDecoder,
            final JsonMapper jsonMapper) throws Exception {
        final AuthenticationEntryPoint unauthenticated = (request, response, exception) -> {
            final boolean tokenSent = exception instanceof InvalidBearerTokenException
                    || request.getHeader(HttpHeaders.AUTHORIZATION) != null;
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE,
                    tokenSent ? "Bearer error=\"invalid_token\"" : "Bearer");
            write(response, jsonMapper, Problems.of(HttpStatus.UNAUTHORIZED, "unauthenticated", "Authentication required",
                    tokenSent ? "The access token is invalid or expired." : "The access token is missing."));
        };
        // CSRF protection stays on. The resource server exempts requests that carry a bearer token, which a
        // browser never adds on its own, so only requests without one are rejected: they are unauthenticated.
        final AccessDeniedHandler forbidden = (request, response, exception) -> {
            if (exception instanceof CsrfException) {
                unauthenticated.commence(request, response,
                        new InsufficientAuthenticationException("No access token", exception));
                return;
            }
            write(response, jsonMapper, Problems.of(HttpStatus.FORBIDDEN, "forbidden", "Not allowed",
                    "Your role does not allow this action."));
        };
        return http
                .securityMatcher("/api/**")
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers(PUBLIC_API + "**").permitAll()
                        .anyRequest().authenticated())
                .csrf(csrf -> csrf.ignoringRequestMatchers(PUBLIC_API + "**"))
                .oauth2ResourceServer(resourceServer -> resourceServer
                        .jwt(jwt -> jwt.decoder(jwtDecoder))
                        .authenticationEntryPoint(unauthenticated)
                        .accessDeniedHandler(forbidden))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(unauthenticated)
                        .accessDeniedHandler(forbidden))
                .sessionManagement(sessions -> sessions.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .build();
    }

    @Bean
    JwtDecoder jwtDecoder(final IdentityProperties properties) {
        if (properties.audience() == null) {
            LOG.warn("openmetrics.identity.audience is not set: every access token is refused. "
                    + "Set it to the identity provider's project ID (docs/identity.md).");
        }
        final String issuer = properties.issuer().toString();
        final OAuth2TokenValidator<Jwt> validator = new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(issuer), audienceValidator(properties.audience()),
                accessTokenValidator());
        return new SupplierJwtDecoder(() -> {
            final NimbusJwtDecoder decoder = properties.jwkSetUri() != null
                    ? NimbusJwtDecoder.withJwkSetUri(properties.jwkSetUri().toString()).build()
                    : JwtDecoders.fromIssuerLocation(issuer);
            decoder.setJwtValidator(validator);
            return decoder;
        });
    }

    /**
     * Accepts a token only if its {@code aud} contains the expected audience; refuses every token when there is
     * none.
     *
     * @param audience the expected audience, or {@code null}
     * @return the validator
     */
    static OAuth2TokenValidator<Jwt> audienceValidator(final @Nullable String audience) {
        final OAuth2Error error = new OAuth2Error("invalid_token", "The token is not intended for this API.", null);
        return token -> audience != null && token.getAudience() != null && token.getAudience().contains(audience)
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(error);
    }

    /**
     * Refuses ID tokens. Zitadel signs ID tokens with the same key and puts the project ID in their {@code aud}
     * as well, so issuer, signature and audience do not tell them apart from access tokens. ID tokens are meant
     * for the client only; they are recognized by the claims that OpenID Connect defines for ID tokens alone
     * (access tokens name their client with {@code client_id}, RFC 9068).
     *
     * @return the validator
     */
    static OAuth2TokenValidator<Jwt> accessTokenValidator() {
        final OAuth2Error error = new OAuth2Error("invalid_token", "The token is not an access token.", null);
        return token -> ID_TOKEN_CLAIMS.stream().anyMatch(token::hasClaim)
                ? OAuth2TokenValidatorResult.failure(error)
                : OAuth2TokenValidatorResult.success();
    }

    private static void write(final HttpServletResponse response, final JsonMapper jsonMapper,
            final ProblemDetail problem) throws IOException {
        final Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", problem.getType().toString());
        body.put("title", problem.getTitle());
        body.put("status", problem.getStatus());
        if (problem.getProperties() != null) {
            body.putAll(problem.getProperties());
        }
        body.put("detail", problem.getDetail());
        response.setStatus(problem.getStatus());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        jsonMapper.writeValue(response.getOutputStream(), body);
    }
}
