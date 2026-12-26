package com.openmetrics.keys;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Problems;
import com.openmetrics.Role;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

/**
 * Secures the requests to {@code /api/**} that carry a secret API key ({@code Authorization: Bearer om_sk_...}),
 * before the identity module's chain for access tokens (docs/ARCHITECTURE.md sections 10.1 and 10.2).
 *
 * <p>Keys are accepted by two sets of reads: the Stats API, {@code GET /api/v1/sites/{site_id}/stats/...}, with the
 * {@code stats:read} scope, and the event schemas, {@code GET /api/v1/sites/{site_id}/event-schemas...}, with the
 * {@code schemas:read} scope (the openmetrics CLI, #126). A key is checked with {@link ApiKeyAuthenticator} on every
 * request: an unknown, revoked or expired key answers {@code 401 unauthenticated}, a key without the scope
 * {@code 403 insufficient_scope}, a key over its rate limit {@code 429 rate_limited}; accepted requests carry the
 * key's {@code RateLimit-*} headers. A key runs at most {@link KeysProperties#statsQueriesPerKey()} Stats API requests
 * at a time, which bounds the query cost one key can cause together with the limits of every stats query; more at
 * once answer {@code 429}. Every other request with a key answers {@code 401 unauthenticated}: keys cannot change
 * anything through this API.
 */
@Configuration(proxyBeanMethods = false)
@OnlyInRoles(Role.APP)
class ApiKeySecurityConfiguration {

    private static final Logger LOG = LoggerFactory.getLogger(ApiKeySecurityConfiguration.class);

    /** The Stats API's paths, which accept keys with {@code stats:read}. */
    static final Pattern STATS_PATH = Pattern.compile("/api/v1/sites/[^/]+/stats/.+");

    /** The event schemas' paths, which accept keys with {@code schemas:read} for reading. */
    static final Pattern SCHEMAS_PATH = Pattern.compile("/api/v1/sites/[^/]+/event-schemas(/[^/]+(/versions(/[^/]+)?)?)?");

    /** Requests allowed per window (contracts/openapi.yaml, {@code RateLimit-Limit}). */
    static final String RATE_LIMIT_LIMIT = "RateLimit-Limit";

    /** Requests left in the window ({@code RateLimit-Remaining}). */
    static final String RATE_LIMIT_REMAINING = "RateLimit-Remaining";

    /** Seconds until the window ends ({@code RateLimit-Reset}). */
    static final String RATE_LIMIT_RESET = "RateLimit-Reset";

    /** The detail of the answer to a key sent to an endpoint that does not accept keys. */
    private static final String KEYS_NOT_ACCEPTED =
            "API keys are accepted by the Stats API and for reading event schemas only. Sign in to use this endpoint.";

    /** Seconds a client should wait after a key could not be checked, or while its other queries run. */
    private static final String RETRY_AFTER_SECONDS = "1";

    @Bean
    @Order(0)
    SecurityFilterChain apiKeySecurityFilterChain(final HttpSecurity http, final ApiKeyAuthenticator authenticator,
            final KeysProperties properties, final JsonMapper jsonMapper) throws Exception {
        final ApiKeyFilter filter = new ApiKeyFilter(authenticator,
                new ApiKeyQueryLimiter(properties.statsQueriesPerKey()), jsonMapper);
        return http
                .securityMatcher(request -> request.getRequestURI().startsWith("/api/")
                        && secret(request) != null)
                .addFilterBefore(filter, AnonymousAuthenticationFilter.class)
                .authorizeHttpRequests(requests -> requests.anyRequest().authenticated())
                // CSRF protection stays on: it checks only writes, which no key may make, so its refusal of a write
                // with a key answers like every other request outside the Stats API.
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint((request, response, exception) ->
                                write(response, jsonMapper, unauthenticated(KEYS_NOT_ACCEPTED)))
                        .accessDeniedHandler((request, response, exception) ->
                                write(response, jsonMapper, unauthenticated(KEYS_NOT_ACCEPTED))))
                .sessionManagement(sessions -> sessions.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .build();
    }

    /**
     * Returns the secret API key of a request: a bearer token that starts with {@code om_sk_}.
     *
     * @param request the request
     * @return the token, or {@code null} if the request carries none (an access token, a tracking key or nothing)
     */
    static @Nullable String secret(final HttpServletRequest request) {
        final @Nullable String authorization = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (authorization == null) {
            return null;
        }
        final String value = authorization.strip();
        final int scheme = "Bearer".length();
        if (value.length() <= scheme || !value.regionMatches(true, 0, "Bearer", 0, scheme)
                || !Character.isWhitespace(value.charAt(scheme))) {
            return null;
        }
        final String token = value.substring(scheme).strip();
        return token.startsWith(ApiKeySecrets.START) ? token : null;
    }

    /**
     * Returns the scope a request needs to be made with a key.
     *
     * @param method the HTTP method
     * @param path the request's path
     * @return {@code stats:read} for the Stats API, {@code schemas:read} for reading event schemas, or {@code null}
     *     where keys are not accepted
     */
    static @Nullable ApiKeyScope scope(final String method, final String path) {
        if (!"GET".equals(method)) {
            return null;
        }
        if (STATS_PATH.matcher(path).matches()) {
            return ApiKeyScope.STATS_READ;
        }
        return SCHEMAS_PATH.matcher(path).matches() ? ApiKeyScope.SCHEMAS_READ : null;
    }

    private static ProblemDetail unauthenticated(final String detail) {
        return Problems.of(HttpStatus.UNAUTHORIZED, "unauthenticated", "Authentication required", detail);
    }

    private static void write(final HttpServletResponse response, final JsonMapper jsonMapper,
            final ProblemDetail problem) throws IOException {
        final Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", Objects.requireNonNull(problem.getType()).toString());
        body.put("title", problem.getTitle());
        body.put("status", problem.getStatus());
        if (problem.getProperties() != null) {
            body.putAll(problem.getProperties());
        }
        body.put("detail", problem.getDetail());
        if (problem.getStatus() == HttpStatus.UNAUTHORIZED.value()) {
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer error=\"invalid_token\"");
        }
        response.setStatus(problem.getStatus());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        jsonMapper.writeValue(response.getOutputStream(), body);
    }

    private static void rateLimitHeaders(final HttpServletResponse response,
            final AuthenticatedApiKey.RateLimit rateLimit) {
        response.setHeader(RATE_LIMIT_LIMIT, Integer.toString(rateLimit.limit()));
        response.setHeader(RATE_LIMIT_REMAINING, Integer.toString(rateLimit.remaining()));
        response.setHeader(RATE_LIMIT_RESET, Long.toString(rateLimit.resetSeconds()));
    }

    /** Authenticates the key of a request that accepts keys, or answers it. Not a bean, so it runs in this chain only. */
    static final class ApiKeyFilter extends OncePerRequestFilter {

        private final ApiKeyAuthenticator authenticator;

        private final ApiKeyQueryLimiter queries;

        private final JsonMapper jsonMapper;

        ApiKeyFilter(final ApiKeyAuthenticator authenticator, final ApiKeyQueryLimiter queries,
                final JsonMapper jsonMapper) {
            this.authenticator = Objects.requireNonNull(authenticator, "authenticator must not be null");
            this.queries = Objects.requireNonNull(queries, "queries must not be null");
            this.jsonMapper = Objects.requireNonNull(jsonMapper, "jsonMapper must not be null");
        }

        @Override
        protected void doFilterInternal(final HttpServletRequest request, final HttpServletResponse response,
                final FilterChain chain) throws ServletException, IOException {
            final String secret = Objects.requireNonNull(secret(request));
            final @Nullable ApiKeyScope scope = scope(request.getMethod(), request.getRequestURI());
            if (scope == null) {
                write(response, jsonMapper, unauthenticated(KEYS_NOT_ACCEPTED));
                return;
            }
            final AuthenticatedApiKey key;
            try {
                key = authenticator.authenticate(secret, scope);
            } catch (final ApiKeyRefusedException refused) {
                refuse(response, refused, scope);
                return;
            } catch (final DataAccessException exception) {
                LOG.warn("API keys cannot be checked", exception);
                response.setHeader(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS);
                write(response, jsonMapper, Problems.of(HttpStatus.SERVICE_UNAVAILABLE, "service_unavailable",
                        "Service temporarily unavailable",
                        "The API key could not be checked. Retry after the Retry-After header."));
                return;
            }
            rateLimitHeaders(response, key.rateLimit());
            if (scope != ApiKeyScope.STATS_READ) {
                // Schema reads are single indexed lookups; only stats queries count against the concurrency limit.
                authenticated(key);
                chain.doFilter(request, response);
                return;
            }
            if (!queries.tryAcquire(key.id())) {
                response.setHeader(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS);
                write(response, jsonMapper, Problems.of(HttpStatus.TOO_MANY_REQUESTS, "rate_limited",
                        "Too many requests", "This API key has too many queries running at the same time. Wait "
                                + "for them, then retry after the Retry-After header."));
                return;
            }
            try {
                authenticated(key);
                chain.doFilter(request, response);
            } finally {
                queries.release(key.id());
            }
        }

        private static void authenticated(final AuthenticatedApiKey key) {
            final SecurityContext context = SecurityContextHolder.getContextHolderStrategy().createEmptyContext();
            context.setAuthentication(new ApiKeyAuthentication(key));
            SecurityContextHolder.getContextHolderStrategy().setContext(context);
        }

        private void refuse(final HttpServletResponse response, final ApiKeyRefusedException refused,
                final ApiKeyScope scope) throws IOException {
            switch (refused.reason()) {
                case INVALID -> write(response, jsonMapper, unauthenticated(
                        "The API key is unknown or was revoked, or a previous secret whose grace period ended. Use "
                                + "a current key from the API keys page."));
                case INSUFFICIENT_SCOPE -> {
                    rateLimitHeaders(response, Objects.requireNonNull(refused.rateLimit()));
                    write(response, jsonMapper, Problems.of(HttpStatus.FORBIDDEN, "insufficient_scope",
                            "API key lacks the required scope",
                            "The API key does not have the " + scope.value() + " scope. Create a key with it."));
                }
                case RATE_LIMITED -> {
                    final AuthenticatedApiKey.RateLimit rateLimit = Objects.requireNonNull(refused.rateLimit());
                    rateLimitHeaders(response, rateLimit);
                    response.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(rateLimit.resetSeconds()));
                    write(response, jsonMapper, Problems.of(HttpStatus.TOO_MANY_REQUESTS, "rate_limited",
                            "Too many requests", "Too many requests for this API key. Retry after the Retry-After "
                                    + "header."));
                }
            }
        }
    }
}
