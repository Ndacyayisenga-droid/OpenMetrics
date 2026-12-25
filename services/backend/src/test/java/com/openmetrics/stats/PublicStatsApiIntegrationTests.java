package com.openmetrics.stats;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.ClickHouse;
import com.openmetrics.identity.TestIdentityProvider;
import com.openmetrics.sites.SiteAccess.ReadableSite;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The public Stats API (docs/ARCHITECTURE.md sections 10.1 and 10.2, #117) over HTTP: the Stats endpoints read with a
 * secret API key with the {@code stats:read} scope, and the credential tests that keys without it, of another
 * organization, revoked or unknown are refused, and that keys are refused by every other endpoint.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class PublicStatsApiIntegrationTests extends AbstractIntegrationTest {

    private static final TestIdentityProvider IDP = new TestIdentityProvider();

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    private static final SecureRandom RANDOM = new SecureRandom();

    /** Requests per API key and window in these tests. */
    private static final int PER_API_KEY = 12;

    @DynamicPropertySource
    static void properties(final DynamicPropertyRegistry registry) {
        registry.add("openmetrics.identity.issuer", () -> TestIdentityProvider.ISSUER);
        registry.add("openmetrics.identity.audience", () -> TestIdentityProvider.AUDIENCE);
        registry.add("openmetrics.identity.jwk-set-uri", () -> IDP.url() + "/jwks");
        registry.add("openmetrics.identity.userinfo-uri", () -> IDP.url() + "/userinfo");
        registry.add("openmetrics.keys.rate-limit-per-key", () -> PER_API_KEY);
    }

    private final LocalDate first = LocalDate.now(StatsDataset.BERLIN).minusDays(100);

    private final LocalDate second = first.plusDays(1);

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    @ClickHouse
    private DataSource clickHouse;

    private final List<UUID> sites = new ArrayList<>();

    private String user;

    private ReadableSite site;

    @BeforeEach
    void signUpWithASiteAndItsEvents() throws IOException, InterruptedException {
        user = signedUp();
        site = site(user);
        StatsDataset.insert(clickHouse, site, first, second);
    }

    @AfterEach
    void deleteUsersAndTheirData() {
        for (final UUID id : sites) {
            new JdbcTemplate(clickHouse).update("DELETE FROM events WHERE site_id = ?", id.toString());
        }
        final List<UUID> users = jdbc.queryForList("SELECT id FROM users WHERE idp_issuer = ?", UUID.class,
                TestIdentityProvider.ISSUER);
        for (final UUID id : users) {
            jdbc.update("""
                    DELETE FROM organizations WHERE id IN (SELECT organization_id FROM memberships WHERE user_id = ?)
                    """, id);
        }
        jdbc.update("DELETE FROM users WHERE idp_issuer = ?", TestIdentityProvider.ISSUER);
    }

    @Test
    void shouldAnswerAKeyWithStatsReadLikeAMemberOfTheOrganization() throws IOException, InterruptedException {
        // GIVEN
        final String secret = apiKey(site.organizationId(), "stats:read");
        final String path = statsPath("aggregate", custom());

        // WHEN
        final HttpResponse<String> withKey = get(path, secret);
        final HttpResponse<String> withToken = get(path, user);

        // THEN
        assertThat(withKey.statusCode()).as(withKey.body()).isEqualTo(200);
        assertThat(json(withKey)).as("the same answer as for a member").isEqualTo(json(withToken));
        assertThat(json(withKey).at("/results/pageviews/value").asLong()).as("pageviews").isPositive();
        assertThat(withKey.headers().firstValue("RateLimit-Limit")).as("RateLimit-Limit")
                .contains(Integer.toString(PER_API_KEY));
        assertThat(withKey.headers().firstValue("RateLimit-Remaining")).as("RateLimit-Remaining")
                .contains(Integer.toString(PER_API_KEY - 1));
        assertThat(withKey.headers().firstValue("RateLimit-Reset")).as("RateLimit-Reset").isPresent();
        assertThat(withToken.headers().firstValue("RateLimit-Limit")).as("no key limit for members").isEmpty();
        assertThat(jdbc.queryForObject("SELECT last_used_at IS NOT NULL FROM api_keys WHERE organization_id = ?",
                Boolean.class, site.organizationId())).as("last use recorded").isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"aggregate", "timeseries", "breakdown?dimension=country", "events", "pages",
        "conversions", "revenue", "realtime", "live"})
    void shouldServeEveryStatsOperationToAKeyWithStatsRead(final String operation)
            throws IOException, InterruptedException {
        // GIVEN
        final String secret = apiKey(site.organizationId(), "stats:read");
        final boolean ranged = !operation.equals("realtime") && !operation.equals("live");
        final String path = "/api/v1/sites/" + site.siteId() + "/stats/" + operation
                + (ranged ? (operation.contains("?") ? "&" : "?") + custom() : "");

        // WHEN
        final HttpResponse<String> response = get(path, secret);

        // THEN
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    }

    @Test
    void shouldAuthorizeAFunnelForAKeyOfTheOrganization() throws IOException, InterruptedException {
        // WHEN: a funnel that does not exist, which only an authorized caller learns
        final HttpResponse<String> response = get("/api/v1/sites/" + site.siteId() + "/stats/funnels/"
                + UUID.randomUUID() + "?" + custom(), apiKey(site.organizationId(), "stats:read"));

        // THEN
        assertThat(response.statusCode()).as(response.body()).isEqualTo(404);
        assertThat(json(response).get("detail").asString()).as("detail").containsIgnoringCase("funnel");
    }

    @Test
    void shouldRefuseAKeyWithoutStatsRead() throws IOException, InterruptedException {
        // WHEN
        final HttpResponse<String> response = get(statsPath("aggregate", custom()),
                apiKey(site.organizationId(), "events:write"));

        // THEN
        assertProblem(response, 403, "insufficient_scope");
        assertThat(json(response).get("detail").asString()).as("detail").contains("stats:read");
        assertThat(response.headers().firstValue("RateLimit-Remaining")).as("counted against the key")
                .contains(Integer.toString(PER_API_KEY - 1));
    }

    @Test
    void shouldNotFindTheSitesOfAnotherOrganization() throws IOException, InterruptedException {
        // GIVEN
        final String otherUser = signedUp();
        final ReadableSite other = site(otherUser);

        // WHEN
        final HttpResponse<String> response = get("/api/v1/sites/" + other.siteId() + "/stats/aggregate?"
                + custom(), apiKey(site.organizationId(), "stats:read"));

        // THEN
        assertProblem(response, 404, "not_found");
    }

    @Test
    void shouldNotFindADeletedSite() throws IOException, InterruptedException {
        // GIVEN
        final String secret = apiKey(site.organizationId(), "stats:read");
        jdbc.update("UPDATE sites SET status = 'deleting' WHERE id = ?", site.siteId());

        // WHEN
        final HttpResponse<String> response = get(statsPath("aggregate", custom()), secret);

        // THEN
        assertProblem(response, 404, "not_found");
    }

    @Test
    void shouldRefuseUnknownAndRevokedKeysAndKeysOfTheWrongFormat() throws IOException, InterruptedException {
        // GIVEN
        final String revoked = apiKey(site.organizationId(), "stats:read");
        assertThat(get(statsPath("aggregate", custom()), revoked).statusCode()).as("before revoking").isEqualTo(200);
        jdbc.update("UPDATE api_keys SET revoked_at = now() WHERE organization_id = ?", site.organizationId());

        // WHEN
        final List<HttpResponse<String>> responses = new ArrayList<>();
        for (final String secret : List.of(revoked, newSecret(), "om_sk_short")) {
            responses.add(get(statsPath("aggregate", custom()), secret));
        }

        // THEN
        for (final HttpResponse<String> response : responses) {
            assertProblem(response, 401, "unauthenticated");
            assertThat(response.headers().firstValue("WWW-Authenticate")).as("WWW-Authenticate")
                    .contains("Bearer error=\"invalid_token\"");
        }
    }

    @Test
    void shouldRefuseATrackingKey() throws IOException, InterruptedException {
        // GIVEN
        final String trackingKey = jdbc.queryForObject("""
                SELECT k.key FROM tracking_keys k JOIN environments e ON e.id = k.environment_id
                WHERE e.site_id = ? LIMIT 1
                """, String.class, site.siteId());

        // WHEN
        final HttpResponse<String> response = get(statsPath("aggregate", custom()), trackingKey);

        // THEN
        assertProblem(response, 401, "unauthenticated");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/v1/me", "/api/v1/organizations", "/api/v1/organizations/{organization}/api-keys",
        "/api/v1/sites/{site}", "/api/v1/sites/{site}/goals"})
    void shouldRefuseKeysOutsideTheStatsApi(final String template) throws IOException, InterruptedException {
        // GIVEN
        final String secret = apiKey(site.organizationId(), "stats:read");
        final String path = template.replace("{organization}", site.organizationId().toString())
                .replace("{site}", site.siteId().toString());

        // WHEN
        final HttpResponse<String> response = get(path, secret);

        // THEN
        assertProblem(response, 401, "unauthenticated");
        assertThat(json(response).get("detail").asString()).as("detail").contains("Stats API");
    }

    @Test
    void shouldRefuseWritesWithAKey() throws IOException, InterruptedException {
        // GIVEN
        final String secret = apiKey(site.organizationId(), "stats:read");
        final HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/sites/"
                        + site.siteId() + "/annotations"))
                .header("Authorization", "Bearer " + secret)
                .header("Content-Type", "application/json")
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .POST(HttpRequest.BodyPublishers.ofString("{\"date\":\"" + first + "\",\"text\":\"Launch\"}"))
                .build();

        // WHEN
        final HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString());

        // THEN: CSRF protection refuses the write before the key is looked at, with the same answer
        assertProblem(response, 401, "unauthenticated");
        assertThat(json(response).get("detail").asString()).as("detail").contains("Stats API");
        assertThat(jdbc.queryForObject("SELECT last_used_at IS NULL FROM api_keys WHERE organization_id = ?",
                Boolean.class, site.organizationId())).as("the key was not used").isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM annotations WHERE site_id = ?", Integer.class,
                site.siteId())).as("annotations").isZero();
    }

    @Test
    void shouldLimitTheRequestsOfAKey() throws IOException, InterruptedException {
        // GIVEN
        final String secret = apiKey(site.organizationId(), "stats:read");
        for (int i = 0; i < PER_API_KEY; i++) {
            assertThat(get(statsPath("realtime", ""), secret).statusCode()).as("request %d", i + 1).isEqualTo(200);
        }

        // WHEN
        final HttpResponse<String> limited = get(statsPath("realtime", ""), secret);
        final HttpResponse<String> member = get(statsPath("realtime", ""), user);
        final HttpResponse<String> otherKey = get(statsPath("realtime", ""),
                apiKey(site.organizationId(), "stats:read"));

        // THEN
        assertProblem(limited, 429, "rate_limited");
        assertThat(limited.headers().firstValue("Retry-After")).as("Retry-After").isPresent();
        assertThat(limited.headers().firstValue("RateLimit-Remaining")).as("RateLimit-Remaining").contains("0");
        assertThat(member.statusCode()).as("members are not limited by the key").isEqualTo(200);
        assertThat(otherKey.statusCode()).as("another key has its own limit").isEqualTo(200);
    }

    private String statsPath(final String operation, final String query) {
        return "/api/v1/sites/" + site.siteId() + "/stats/" + operation + (query.isEmpty() ? "" : "?" + query);
    }

    private String custom() {
        return "range=custom&from=" + first + "&to=" + second;
    }

    private static void assertProblem(final HttpResponse<String> response, final int status, final String code) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        assertThat(response.headers().firstValue("Content-Type")).as("content type")
                .hasValueSatisfying(type -> assertThat(type).startsWith("application/problem+json"));
        assertThat(json(response).get("code").asString()).as("code").isEqualTo(code);
    }

    private static String signedUp() {
        final String subject = "user-" + UUID.randomUUID();
        IDP.userinfo(subject, Map.of("sub", subject, "email", subject + "@example.com", "email_verified", true,
                "name", "Ada Lovelace"));
        return IDP.token(subject);
    }

    private ReadableSite site(final String token) throws IOException, InterruptedException {
        final String organization = json(get("/api/v1/organizations", token)).get("data").get(0).get("id").asString();
        final HttpRequest request = HttpRequest.newBuilder(
                        URI.create("http://localhost:" + port + "/api/v1/organizations/" + organization + "/sites"))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(Map.of("name", "Shop",
                        "timezone", "Europe/Berlin", "hostnames", List.of("shop.example.com")))))
                .build();
        final UUID id = UUID.fromString(
                json(HTTP.send(request, HttpResponse.BodyHandlers.ofString())).get("id").asString());
        sites.add(id);
        return new ReadableSite(UUID.fromString(organization), id, "Europe/Berlin", "EUR");
    }

    private String apiKey(final UUID organization, final String scope) {
        final String secret = newSecret();
        jdbc.update("INSERT INTO api_keys (organization_id, name, scopes, prefix, key_hash) VALUES (?, ?, ?, ?, ?)",
                organization, "Reporting", new String[] {scope}, secret.substring(0, 14), sha256(secret));
        return secret;
    }

    private static String newSecret() {
        final StringBuilder secret = new StringBuilder("om_sk_");
        final String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
        for (int i = 0; i < 40; i++) {
            secret.append(alphabet.charAt(RANDOM.nextInt(alphabet.length())));
        }
        return secret.toString();
    }

    private static byte[] sha256(final String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.US_ASCII));
        } catch (final NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private HttpResponse<String> get(final String path, final String token) throws IOException, InterruptedException {
        final HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Authorization", "Bearer " + token)
                .GET()
                .build();
        return HTTP.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private static JsonNode json(final HttpResponse<String> response) {
        return JSON.readTree(response.body());
    }
}
