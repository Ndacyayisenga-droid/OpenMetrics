package com.openmetrics.keys;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import jakarta.servlet.FilterChain;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class ApiKeySecurityConfigurationTests {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final String SECRET = "om_sk_" + "a".repeat(40);

    private static final String STATS = "/api/v1/sites/0193b9e2-6c1d-7c4a-9f2e-6a1d2b3c4d5e/stats/aggregate";

    private static final AuthenticatedApiKey KEY = new AuthenticatedApiKey(UUID.randomUUID(), UUID.randomUUID(),
            Set.of(ApiKeyScope.STATS_READ), new AuthenticatedApiKey.RateLimit(600, 599, 60));

    private final ApiKeyAuthenticator authenticator = mock(ApiKeyAuthenticator.class);

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    private static MockHttpServletRequest request(final String method, final String path,
            final @Nullable String authorization) {
        final MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        if (authorization != null) {
            request.addHeader("Authorization", authorization);
        }
        return request;
    }

    private ApiKeySecurityConfiguration.ApiKeyFilter filter(final int queriesPerKey) {
        return new ApiKeySecurityConfiguration.ApiKeyFilter(authenticator, new ApiKeyQueryLimiter(queriesPerKey), JSON);
    }

    private static JsonNode body(final MockHttpServletResponse response) throws Exception {
        return JSON.readTree(response.getContentAsString());
    }

    @ParameterizedTest(name = "[{0}] -> [{1}]")
    @CsvSource(delimiter = '|', nullValues = "NULL", textBlock = """
        Bearer om_sk_abc           | om_sk_abc
        bearer   om_sk_abc         | om_sk_abc
        '  BEARER om_sk_abc  '     | om_sk_abc
        Bearer om_pk_0123456789abcdef | NULL
        Bearer eyJhbGciOiJSUzI1NiJ9 | NULL
        Basic om_sk_abc            | NULL
        Bearerom_sk_abc            | NULL
        Bearer                     | NULL
        NULL                       | NULL
        """)
    void shouldFindTheSecretOfABearerHeaderThatStartsLikeAnApiKey(final @Nullable String authorization,
            final @Nullable String secret) {
        assertThat(ApiKeySecurityConfiguration.secret(request("GET", STATS, authorization))).isEqualTo(secret);
    }

    @ParameterizedTest
    @CsvSource({
        "/api/v1/sites/abc/stats/aggregate, true",
        "/api/v1/sites/abc/stats/funnels/def, true",
        "/api/v1/sites/abc/stats/, false",
        "/api/v1/sites/abc/goals, false",
        "/api/v1/sites/abc/def/stats/aggregate, false",
        "/api/v1/organizations/abc/api-keys, false"
    })
    void shouldAcceptKeysOnTheStatsPathsOnly(final String path, final boolean stats) {
        assertThat(ApiKeySecurityConfiguration.STATS_PATH.matcher(path).matches()).isEqualTo(stats);
    }

    @ParameterizedTest
    @CsvSource({
        "/api/v1/sites/abc/event-schemas, true",
        "/api/v1/sites/abc/event-schemas/checkout, true",
        "/api/v1/sites/abc/event-schemas/checkout/versions, true",
        "/api/v1/sites/abc/event-schemas/checkout/versions/2, true",
        "/api/v1/sites/abc/event-schemas/, false",
        "/api/v1/sites/abc/event-schemas/checkout/versions/2/x, false",
        "/api/v1/sites/abc/event-schemas/checkout/other, false",
        "/api/v1/sites/abc/def/event-schemas, false",
        "/api/v1/sites/abc/observed-events, false"
    })
    void shouldMatchTheEventSchemaReadPaths(final String path, final boolean schemas) {
        assertThat(ApiKeySecurityConfiguration.SCHEMAS_PATH.matcher(path).matches()).isEqualTo(schemas);
    }

    @ParameterizedTest(name = "{0} {1} -> {2}")
    @CsvSource(nullValues = "NULL", textBlock = """
        GET,    /api/v1/sites/abc/stats/aggregate,                   STATS_READ
        GET,    /api/v1/sites/abc/event-schemas,                     SCHEMAS_READ
        GET,    /api/v1/sites/abc/event-schemas/checkout/versions/1, SCHEMAS_READ
        PUT,    /api/v1/sites/abc/event-schemas/checkout,            NULL
        POST,   /api/v1/sites/abc/event-schemas/checkout/versions,   NULL
        DELETE, /api/v1/sites/abc/event-schemas/checkout,            NULL
        POST,   /api/v1/sites/abc/stats/aggregate,                   NULL
        GET,    /api/v1/sites/abc/goals,                             NULL
        """)
    void shouldNeedTheScopeOfTheReadEndpoint(final String method, final String path,
            final @Nullable ApiKeyScope scope) {
        assertThat(ApiKeySecurityConfiguration.scope(method, path)).isEqualTo(scope);
    }

    @Test
    void shouldReadSchemasWithASchemasKeyWithoutCountingItAsAStatsQuery() throws Exception {
        // GIVEN: a limiter that has no room left for the key
        final AuthenticatedApiKey key = new AuthenticatedApiKey(KEY.id(), KEY.organizationId(),
                Set.of(ApiKeyScope.SCHEMAS_READ), KEY.rateLimit());
        when(authenticator.authenticate(SECRET, ApiKeyScope.SCHEMAS_READ)).thenReturn(key);
        final ApiKeyQueryLimiter limiter = new ApiKeyQueryLimiter(1);
        assertThat(limiter.tryAcquire(key.id())).isTrue();
        final List<Optional<AuthenticatedApiKey>> seen = new ArrayList<>();
        final MockHttpServletResponse response = new MockHttpServletResponse();

        // WHEN
        new ApiKeySecurityConfiguration.ApiKeyFilter(authenticator, limiter, JSON).doFilter(
                request("GET", "/api/v1/sites/abc/event-schemas/checkout", "Bearer " + SECRET), response,
                (request, ignored) -> seen.add(ApiKeyAuthentication.current()));

        // THEN
        assertThat(seen).as("the key in the controller").containsExactly(Optional.of(key));
        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getHeader("RateLimit-Remaining")).isEqualTo("599");
        assertThat(limiter.tracked()).as("only the earlier query").isEqualTo(1);
    }

    @Test
    void shouldNameTheMissingScope() throws Exception {
        // GIVEN
        when(authenticator.authenticate(SECRET, ApiKeyScope.SCHEMAS_READ)).thenThrow(new ApiKeyRefusedException(
                ApiKeyRefusedException.Reason.INSUFFICIENT_SCOPE, KEY.rateLimit()));
        final MockHttpServletResponse response = new MockHttpServletResponse();

        // WHEN
        filter(4).doFilter(request("GET", "/api/v1/sites/abc/event-schemas", "Bearer " + SECRET), response,
                mock(FilterChain.class));

        // THEN
        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(body(response).get("detail").asString()).contains("schemas:read");
    }

    @Test
    void shouldAuthenticateTheRequestWithTheKeyAndAddItsRateLimit() throws Exception {
        // GIVEN
        when(authenticator.authenticate(SECRET, ApiKeyScope.STATS_READ)).thenReturn(KEY);
        final List<Optional<AuthenticatedApiKey>> seen = new ArrayList<>();
        final MockHttpServletResponse response = new MockHttpServletResponse();

        // WHEN
        filter(4).doFilter(request("GET", STATS, "Bearer " + SECRET), response,
                (request, ignored) -> seen.add(ApiKeyAuthentication.current()));

        // THEN
        assertThat(seen).as("the key in the controller").containsExactly(Optional.of(KEY));
        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getHeader("RateLimit-Limit")).isEqualTo("600");
        assertThat(response.getHeader("RateLimit-Remaining")).isEqualTo("599");
        assertThat(response.getHeader("RateLimit-Reset")).isEqualTo("60");
    }

    @ParameterizedTest
    @CsvSource({"POST, " + STATS, "GET, /api/v1/organizations", "DELETE, /api/v1/sites/abc",
        "PUT, /api/v1/sites/abc/event-schemas/checkout"})
    void shouldRefuseKeysOutsideTheStatsApiWithoutCheckingThem(final String method, final String path)
            throws Exception {
        // GIVEN
        final MockHttpServletResponse response = new MockHttpServletResponse();
        final FilterChain chain = mock(FilterChain.class);

        // WHEN
        filter(4).doFilter(request(method, path, "Bearer " + SECRET), response, chain);

        // THEN
        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(body(response).get("code").asString()).isEqualTo("unauthenticated");
        assertThat(response.getHeader("WWW-Authenticate")).isEqualTo("Bearer error=\"invalid_token\"");
        verifyNoInteractions(authenticator, chain);
    }

    @Test
    void shouldAnswerARefusedKey() throws Exception {
        // GIVEN
        final AuthenticatedApiKey.RateLimit limit = new AuthenticatedApiKey.RateLimit(600, 0, 17);
        when(authenticator.authenticate(eq("om_sk_invalid"), any()))
                .thenThrow(new ApiKeyRefusedException(ApiKeyRefusedException.Reason.INVALID, null));
        when(authenticator.authenticate(eq("om_sk_unscoped"), any()))
                .thenThrow(new ApiKeyRefusedException(ApiKeyRefusedException.Reason.INSUFFICIENT_SCOPE, limit));
        when(authenticator.authenticate(eq("om_sk_limited"), any()))
                .thenThrow(new ApiKeyRefusedException(ApiKeyRefusedException.Reason.RATE_LIMITED, limit));
        when(authenticator.authenticate(eq("om_sk_down"), any()))
                .thenThrow(new DataAccessResourceFailureException("connection refused"));
        final FilterChain chain = mock(FilterChain.class);

        // WHEN
        final MockHttpServletResponse invalid = new MockHttpServletResponse();
        filter(4).doFilter(request("GET", STATS, "Bearer om_sk_invalid"), invalid, chain);
        final MockHttpServletResponse unscoped = new MockHttpServletResponse();
        filter(4).doFilter(request("GET", STATS, "Bearer om_sk_unscoped"), unscoped, chain);
        final MockHttpServletResponse limited = new MockHttpServletResponse();
        filter(4).doFilter(request("GET", STATS, "Bearer om_sk_limited"), limited, chain);
        final MockHttpServletResponse down = new MockHttpServletResponse();
        filter(4).doFilter(request("GET", STATS, "Bearer om_sk_down"), down, chain);

        // THEN
        assertThat(invalid.getStatus()).as("invalid").isEqualTo(401);
        assertThat(body(invalid).get("code").asString()).isEqualTo("unauthenticated");
        assertThat(unscoped.getStatus()).as("unscoped").isEqualTo(403);
        assertThat(body(unscoped).get("code").asString()).isEqualTo("insufficient_scope");
        assertThat(unscoped.getHeader("RateLimit-Remaining")).isEqualTo("0");
        assertThat(limited.getStatus()).as("limited").isEqualTo(429);
        assertThat(body(limited).get("code").asString()).isEqualTo("rate_limited");
        assertThat(limited.getHeader("Retry-After")).isEqualTo("17");
        assertThat(limited.getHeader("RateLimit-Reset")).isEqualTo("17");
        assertThat(down.getStatus()).as("down").isEqualTo(503);
        assertThat(body(down).get("code").asString()).isEqualTo("service_unavailable");
        assertThat(down.getHeader("Retry-After")).isEqualTo("1");
        assertThat(down.getContentType()).isEqualTo("application/problem+json");
        verifyNoInteractions(chain);
    }

    @Test
    void shouldRefuseMoreQueriesOfAKeyAtATimeThanItsLimitAndReleaseThemWhenTheyEnd() throws Exception {
        // GIVEN: a request of the key that is still running when the next one comes
        when(authenticator.authenticate(SECRET, ApiKeyScope.STATS_READ)).thenReturn(KEY);
        final ApiKeyQueryLimiter limiter = new ApiKeyQueryLimiter(1);
        final ApiKeySecurityConfiguration.ApiKeyFilter filter =
                new ApiKeySecurityConfiguration.ApiKeyFilter(authenticator, limiter, JSON);
        final MockHttpServletResponse concurrent = new MockHttpServletResponse();

        // WHEN
        filter.doFilter(request("GET", STATS, "Bearer " + SECRET), new MockHttpServletResponse(),
                (request, response) -> filter.doFilter(request("GET", STATS, "Bearer " + SECRET), concurrent,
                        mock(FilterChain.class)));
        final MockHttpServletResponse after = new MockHttpServletResponse();
        filter.doFilter(request("GET", STATS, "Bearer " + SECRET), after, mock(FilterChain.class));

        // THEN
        assertThat(concurrent.getStatus()).as("while the first runs").isEqualTo(429);
        assertThat(body(concurrent).get("code").asString()).isEqualTo("rate_limited");
        assertThat(concurrent.getHeader("Retry-After")).isEqualTo("1");
        assertThat(after.getStatus()).as("after the first ended").isEqualTo(200);
        assertThat(limiter.tracked()).as("nothing running").isZero();
    }

    @Test
    void shouldReleaseAQueryThatFails() throws Exception {
        // GIVEN
        when(authenticator.authenticate(SECRET, ApiKeyScope.STATS_READ)).thenReturn(KEY);
        final ApiKeyQueryLimiter limiter = new ApiKeyQueryLimiter(1);
        final ApiKeySecurityConfiguration.ApiKeyFilter filter =
                new ApiKeySecurityConfiguration.ApiKeyFilter(authenticator, limiter, JSON);

        // WHEN
        assertThatThrownBy(() -> filter.doFilter(request("GET", STATS, "Bearer " + SECRET),
                new MockHttpServletResponse(), (request, response) -> {
                    throw new IllegalStateException("query failed");
                })).hasMessage("query failed");

        // THEN
        assertThat(limiter.tracked()).isZero();
    }

    @Nested
    class QueryLimiter {

        @Test
        void shouldCountEveryKeyOnItsOwn() {
            // GIVEN
            final ApiKeyQueryLimiter limiter = new ApiKeyQueryLimiter(2);
            final UUID key = UUID.randomUUID();
            final UUID other = UUID.randomUUID();

            // WHEN / THEN
            assertThat(limiter.tryAcquire(key)).as("first").isTrue();
            assertThat(limiter.tryAcquire(key)).as("second").isTrue();
            assertThat(limiter.tryAcquire(key)).as("third").isFalse();
            assertThat(limiter.tryAcquire(other)).as("another key").isTrue();
            limiter.release(key);
            assertThat(limiter.tryAcquire(key)).as("after one ended").isTrue();
            limiter.release(key);
            limiter.release(key);
            limiter.release(other);
            assertThat(limiter.tracked()).as("keys with nothing running are dropped").isZero();
            limiter.release(key);
            assertThat(limiter.tracked()).as("a release too many").isZero();
        }

        @Test
        void shouldNeedAPositiveLimit() {
            assertThatThrownBy(() -> new ApiKeyQueryLimiter(0)).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void shouldNotFindAKeyWithoutApiKeyAuthentication() {
        assertThat(ApiKeyAuthentication.current()).isEmpty();
        assertThat(new ApiKeyAuthentication(KEY).toString()).doesNotContain(SECRET)
                .contains(KEY.id().toString());
    }
}
