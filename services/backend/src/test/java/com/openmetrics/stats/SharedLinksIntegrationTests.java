package com.openmetrics.stats;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.ClickHouse;
import com.openmetrics.identity.TestIdentityProvider;
import com.openmetrics.plans.Feature;
import com.openmetrics.plans.TestPlans;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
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
 * Shared dashboard links end to end (feature A19; contracts/openapi.yaml, Sharing and Shared dashboards tags):
 * creating, listing and revoking with the roles of the organization, the public operations that read only the link's
 * site and views, passwords with their grants, expiry, revoking, and the per-link limits. That other organizations
 * cannot reach the links is checked by {@code TenantIsolationIntegrationTests}.
 *
 * <p>The numbers are read for {@code today}, which the stats always read from the raw events, so rollups built by
 * other test classes never count. Requests commit in the server's threads, so the users of the test provider,
 * everything they created and the sites' events are deleted after each test.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
        "openmetrics.sharing.password-attempts=3",
        "openmetrics.sharing.views-per-window=30"})
class SharedLinksIntegrationTests extends AbstractIntegrationTest {

    private static final TestIdentityProvider IDP = new TestIdentityProvider();

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final String PASSWORD = "correct horse battery";

    @DynamicPropertySource
    static void identityProvider(final DynamicPropertyRegistry registry) {
        registry.add("openmetrics.identity.issuer", () -> TestIdentityProvider.ISSUER);
        registry.add("openmetrics.identity.audience", () -> TestIdentityProvider.AUDIENCE);
        registry.add("openmetrics.identity.jwk-set-uri", () -> IDP.url() + "/jwks");
        registry.add("openmetrics.identity.userinfo-uri", () -> IDP.url() + "/userinfo");
    }

    private final LocalDate today = LocalDate.now(StatsDataset.BERLIN);

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    @ClickHouse
    private DataSource clickHouse;

    private String owner;

    private UUID organization;

    /** A site of {@link #organization}, in Europe/Berlin. */
    private String site;

    /** Another site of {@link #organization}, with events of its own. */
    private String otherSite;

    @BeforeEach
    void signUpOwnerWithTwoSites() throws IOException, InterruptedException {
        owner = signedUp("Ada Lovelace");
        organization = UUID.fromString(json(send("GET", "/api/v1/organizations", owner, null))
                .get("data").get(0).get("id").asString());
        site = site("Shop");
        otherSite = site("Blog");
    }

    @AfterEach
    void deleteUsersAndTheirData() {
        new JdbcTemplate(clickHouse).update("DELETE FROM events WHERE site_id IN (?, ?)", site, otherSite);
        final List<UUID> users = jdbc.queryForList("SELECT id FROM users WHERE idp_issuer = ?", UUID.class,
                TestIdentityProvider.ISSUER);
        for (final UUID user : users) {
            jdbc.update("DELETE FROM audit_log WHERE actor_id = ?", user);
            jdbc.update("""
                    DELETE FROM organizations WHERE id IN (SELECT organization_id FROM memberships WHERE user_id = ?)
                    """, user);
        }
        jdbc.update("DELETE FROM users WHERE idp_issuer = ?", TestIdentityProvider.ISSUER);
    }

    @Nested
    class Managing {

        @Test
        void shouldCreateALinkWhoseTokenAndPasswordAreStoredOnlyAsHashes() throws Exception {
            // GIVEN
            final String expires = Instant.now().plus(30, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS).toString();

            // WHEN
            final HttpResponse<String> created = send("POST", links(), owner, JSON.writeValueAsString(Map.of(
                    "name", " Board ", "sections", List.of("pages", "traffic"), "password", PASSWORD,
                    "expires_at", expires)));

            // THEN
            assertThat(created.statusCode()).as("status code (%s)", created.body()).isEqualTo(201);
            final String token = json(created).get("token").asString();
            assertThat(token).matches("[A-Za-z0-9_-]{43}");
            final JsonNode link = json(created).get("link");
            assertThat(link.get("name").asString()).isEqualTo("Board");
            assertThat(link.get("sections").toString()).as("sections, in the contract's order")
                    .isEqualTo("[\"traffic\",\"pages\"]");
            assertThat(link.get("password_protected").asBoolean()).isTrue();
            assertThat(Instant.parse(link.get("expires_at").asString())).isEqualTo(Instant.parse(expires));
            assertThat(link.get("last_viewed_at").isNull()).as("last_viewed_at").isTrue();
            final Map<String, Object> row = jdbc.queryForMap(
                    "SELECT token_hash, password_hash FROM shared_links WHERE id = ?::uuid",
                    link.get("id").asString());
            assertThat((byte[]) row.get("token_hash")).isEqualTo(sha256(token));
            assertThat((String) row.get("password_hash")).doesNotContain(PASSWORD).isNotBlank();
            final HttpResponse<String> listed = send("GET", links(), owner, null);
            assertThat(listed.statusCode()).isEqualTo(200);
            assertThat(listed.body()).as("the list never shows the token").doesNotContain(token)
                    .contains(link.get("id").asString());
            assertThat(jdbc.queryForList("SELECT details->>'sections' FROM audit_log WHERE action = ?"
                    + " AND details->>'shared_link_id' = ?", String.class, "shared_link.created",
                    link.get("id").asString())).containsExactly("traffic,pages");
        }

        @Test
        void shouldLetOnlyOwnersAndAdminsManageLinks() throws Exception {
            // GIVEN
            final String viewer = member("viewer");
            final String admin = member("admin");
            final String body = JSON.writeValueAsString(Map.of("name", "Board", "sections", List.of("traffic")));

            // WHEN
            final HttpResponse<String> byViewer = send("POST", links(), viewer, body);
            final HttpResponse<String> listByViewer = send("GET", links(), viewer, null);
            final HttpResponse<String> byAdmin = send("POST", links(), admin, body);

            // THEN
            assertProblem(byViewer, 403, "forbidden");
            assertProblem(listByViewer, 403, "forbidden");
            assertThat(byAdmin.statusCode()).as("status code for an admin (%s)", byAdmin.body()).isEqualTo(201);
            final String id = json(byAdmin).get("link").get("id").asString();
            assertProblem(send("DELETE", links() + "/" + id, viewer, null), 403, "forbidden");
        }

        @Test
        void shouldRefuseABlankNameAndAnExpiryInThePastOrTooFarAhead() throws Exception {
            // WHEN
            final HttpResponse<String> blank = send("POST", links(), owner, JSON.writeValueAsString(Map.of(
                    "name", "   ", "sections", List.of("traffic"),
                    "expires_at", Instant.now().minusSeconds(60).toString())));
            final HttpResponse<String> late = send("POST", links(), owner, JSON.writeValueAsString(Map.of(
                    "name", "Board", "sections", List.of("traffic"),
                    "expires_at", Instant.now().plus(400, ChronoUnit.DAYS).toString())));
            final HttpResponse<String> shortPassword = send("POST", links(), owner, JSON.writeValueAsString(Map.of(
                    "name", "Board", "sections", List.of("traffic"), "password", "short")));

            // THEN
            assertProblem(blank, 422, "validation_failed");
            assertThat(pointers(blank)).containsExactlyInAnyOrder("/name", "/expires_at");
            assertThat(pointers(late)).containsExactly("/expires_at");
            assertProblem(shortPassword, 422, "validation_failed");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM shared_links WHERE site_id = ?::uuid",
                    Integer.class, site)).isZero();
        }

        @Test
        void shouldRefuseTheFiftyFirstLink() throws Exception {
            // GIVEN
            for (int i = 0; i < SharedLinks.MAX_LINKS; i++) {
                jdbc.update("INSERT INTO shared_links (site_id, name, token_hash, sections)"
                        + " VALUES (?::uuid, 'Link', sha256(gen_random_uuid()::text::bytea), ARRAY['traffic'])", site);
            }

            // WHEN
            final HttpResponse<String> created = send("POST", links(), owner,
                    JSON.writeValueAsString(Map.of("name", "One more", "sections", List.of("traffic"))));

            // THEN
            assertProblem(created, 409, "conflict");
        }

        @Test
        void shouldRefuseTheLinkAfterThePlansLimit() throws Exception {
            // GIVEN: a plan with one link per site, used
            new TestPlans(jdbc).onPlan(organization, Map.of(Feature.SHARED_LINKS, 1L));
            create(List.of("traffic"), null);

            // WHEN
            final HttpResponse<String> refused = send("POST", links(), owner,
                    JSON.writeValueAsString(Map.of("name", "One more", "sections", List.of("traffic"))));
            new TestPlans(jdbc).onPlan(organization, Map.of());
            final HttpResponse<String> notIncluded = send("POST", links(), owner,
                    JSON.writeValueAsString(Map.of("name", "Another", "sections", List.of("traffic"))));

            // THEN
            assertProblem(refused, 409, "conflict");
            assertThat(json(refused).get("detail").asString()).as("detail")
                    .isEqualTo("Your plan allows a site at most 1 shared links. Revoke one to add another.");
            assertProblem(notIncluded, 409, "conflict");
            assertThat(json(notIncluded).get("detail").asString()).as("detail without links in the plan")
                    .isEqualTo("Your plan does not include shared links.");
        }

        @Test
        void shouldRefuseARevokedLinkAtOnce() throws Exception {
            // GIVEN
            final JsonNode created = create(List.of("traffic"), null);
            final String token = created.get("token").asString();
            final String id = created.get("link").get("id").asString();
            assertThat(publicPost("describe", Map.of("token", token)).statusCode()).isEqualTo(200);

            // WHEN
            final HttpResponse<String> revoked = send("DELETE", links() + "/" + id, owner, null);

            // THEN
            assertThat(revoked.statusCode()).as("status code (%s)", revoked.body()).isEqualTo(204);
            assertProblem(publicPost("describe", Map.of("token", token)), 404, "not_found");
            assertProblem(publicPost("view", Map.of("token", token)), 404, "not_found");
            assertProblem(send("DELETE", links() + "/" + id, owner, null), 404, "not_found");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'shared_link.revoked'"
                    + " AND details->>'shared_link_id' = ?", Integer.class, id)).isEqualTo(1);
        }

        @Test
        void shouldNotRevokeALinkThroughAnotherSite() throws Exception {
            // GIVEN
            final String id = create(List.of("traffic"), null).get("link").get("id").asString();

            // WHEN
            final HttpResponse<String> revoked = send("DELETE", "/api/v1/sites/" + otherSite + "/shared-links/" + id,
                    owner, null);

            // THEN
            assertProblem(revoked, 404, "not_found");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM shared_links WHERE id = ?::uuid", Integer.class,
                    id)).isEqualTo(1);
        }
    }

    @Nested
    class Viewing {

        @Test
        void shouldDescribeALinkWithoutNumbers() throws Exception {
            // GIVEN
            final String token = create(List.of("goals", "traffic"), null).get("token").asString();

            // WHEN
            final HttpResponse<String> described = publicPost("describe", Map.of("token", token));

            // THEN
            assertThat(described.statusCode()).as("status code (%s)", described.body()).isEqualTo(200);
            final JsonNode info = json(described);
            assertThat(info.get("site_name").asString()).isEqualTo("Shop");
            assertThat(info.get("sections").toString()).isEqualTo("[\"traffic\",\"goals\"]");
            assertThat(info.get("password_required").asBoolean()).isFalse();
            assertThat(info.get("expires_at").isNull()).isTrue();
        }

        @Test
        void shouldShowOnlyTheSharedViewsOfTheLinksSite() throws Exception {
            // GIVEN
            events();
            final String token = create(List.of("pages"), null).get("token").asString();

            // WHEN
            final HttpResponse<String> viewed = publicPost("view", Map.of("token", token, "range", "today"));

            // THEN
            assertThat(viewed.statusCode()).as("status code (%s)", viewed.body()).isEqualTo(200);
            final JsonNode dashboard = json(viewed);
            assertThat(dashboard.get("site_name").asString()).isEqualTo("Shop");
            assertThat(dashboard.get("aggregate").isNull()).as("aggregate").isTrue();
            assertThat(dashboard.get("timeseries").isNull()).as("timeseries").isTrue();
            assertThat(dashboard.get("conversions").isNull()).as("conversions").isTrue();
            assertThat(dashboard.get("grant").isNull()).as("grant").isTrue();
            assertThat(dashboard.get("breakdowns")).hasSize(1);
            final JsonNode pages = dashboard.get("breakdowns").get(0);
            assertThat(pages.get("dimension").asString()).isEqualTo("page");
            assertThat(pages.get("site_id").asString()).isEqualTo(site);
            assertThat(rows(pages)).as("only the link's site").containsExactly("/pricing 2", "/ 1");
            assertThat(jdbc.queryForObject("SELECT last_viewed_at IS NOT NULL FROM shared_links"
                    + " WHERE token_hash = ?", Boolean.class, (Object) sha256(token))).isTrue();
        }

        @Test
        void shouldShowTheTrafficDevicesAndGoalsOfTheRange() throws Exception {
            // GIVEN
            events();
            final HttpResponse<String> goal = send("POST", "/api/v1/sites/" + site + "/goals", owner,
                    JSON.writeValueAsString(Map.of("name", "Signup", "type", "event", "event_name", "signup")));
            assertThat(goal.statusCode()).as("status code of the goal (%s)", goal.body()).isEqualTo(201);
            final String token = create(List.of("goals", "devices", "traffic"), null).get("token").asString();

            // WHEN
            final JsonNode dashboard = json(publicPost("view", Map.of("token", token, "range", "today")));

            // THEN
            assertThat(dashboard.get("range").get("preset").asString()).isEqualTo("today");
            final JsonNode results = dashboard.get("aggregate").get("results");
            assertThat(results.get("visitors").get("value").asLong()).isEqualTo(2);
            assertThat(results.get("pageviews").get("value").asLong()).isEqualTo(3);
            assertThat(results.has("custom_events")).as("only the shared totals").isFalse();
            assertThat(dashboard.get("aggregate").get("comparison").get("range").get("to").asString())
                    .as("the previous period").isEqualTo(today.minusDays(1).toString());
            assertThat(dashboard.get("timeseries").get("interval").asString()).as("today per hour").isEqualTo("hour");
            final List<String> dimensions = new ArrayList<>();
            dashboard.get("breakdowns").forEach(breakdown -> dimensions.add(breakdown.get("dimension").asString()));
            assertThat(dimensions).containsExactly("device", "browser", "os");
            final JsonNode signup = dashboard.get("conversions").get("goals").get(0);
            assertThat(signup.get("name").asString()).isEqualTo("Signup");
            assertThat(signup.get("conversions").asLong()).isEqualTo(1);
        }

        @Test
        void shouldAcceptOnlyTheTokenRangeAndPassword() throws Exception {
            // GIVEN
            final String token = create(List.of("traffic"), null).get("token").asString();
            final Map<String, Object> withSite = new HashMap<>(Map.of("token", token));
            withSite.put("site_id", otherSite);

            // WHEN
            final HttpResponse<String> other = publicPost("view", withSite);
            final HttpResponse<String> custom = publicPost("view", Map.of("token", token, "range", "custom"));
            final HttpResponse<String> malformed = publicPost("view", Map.of("token", "not a token"));

            // THEN
            assertThat(other.statusCode()).as("a site in the body (%s)", other.body()).isIn(400, 422);
            assertThat(custom.statusCode()).as("a custom range (%s)", custom.body()).isIn(400, 422);
            assertThat(malformed.statusCode()).as("a malformed token (%s)", malformed.body()).isIn(400, 422);
        }

        @Test
        void shouldRefuseAnExpiredLink() throws Exception {
            // GIVEN
            final String token = create(List.of("traffic"), null).get("token").asString();
            jdbc.update("UPDATE shared_links SET expires_at = now() - interval '1 second' WHERE token_hash = ?",
                    (Object) sha256(token));

            // WHEN / THEN
            assertProblem(publicPost("describe", Map.of("token", token)), 404, "not_found");
            assertProblem(publicPost("view", Map.of("token", token)), 404, "not_found");
        }

        @Test
        void shouldAskForThePasswordAndAnswerWithAGrant() throws Exception {
            // GIVEN
            final String token = create(List.of("traffic"), PASSWORD).get("token").asString();
            assertThat(json(publicPost("describe", Map.of("token", token))).get("password_required").asBoolean())
                    .isTrue();

            // WHEN
            final HttpResponse<String> without = publicPost("view", Map.of("token", token));
            final HttpResponse<String> wrong = publicPost("view", Map.of("token", token, "password", "wrong password"));
            final HttpResponse<String> right = publicPost("view", Map.of("token", token, "password", PASSWORD));

            // THEN
            assertProblem(without, 403, "forbidden");
            assertProblem(wrong, 403, "forbidden");
            assertThat(right.statusCode()).as("status code (%s)", right.body()).isEqualTo(200);
            final String grant = json(right).get("grant").asString();
            assertThat(Instant.parse(json(right).get("grant_expires_at").asString()))
                    .isBetween(Instant.now().plus(11, ChronoUnit.HOURS), Instant.now().plus(13, ChronoUnit.HOURS));
            final HttpResponse<String> granted = publicPost("view", Map.of("token", token, "grant", grant));
            assertThat(granted.statusCode()).as("with the grant (%s)", granted.body()).isEqualTo(200);
            assertThat(json(granted).get("grant").asString()).isEqualTo(grant);
            final String forged = grant.substring(0, grant.indexOf('.') + 1) + "A".repeat(43);
            assertProblem(publicPost("view", Map.of("token", token, "grant", forged)), 403, "forbidden");
        }

        @Test
        void shouldEndGrantsWhenThePasswordChanges() throws Exception {
            // GIVEN
            final String token = create(List.of("traffic"), PASSWORD).get("token").asString();
            final String grant = json(publicPost("view", Map.of("token", token, "password", PASSWORD)))
                    .get("grant").asString();

            // WHEN
            jdbc.update("UPDATE shared_links SET password_hash = password_hash || 'x' WHERE token_hash = ?",
                    (Object) sha256(token));

            // THEN
            assertProblem(publicPost("view", Map.of("token", token, "grant", grant)), 403, "forbidden");
        }

        @Test
        void shouldLimitPasswordAttemptsPerLink() throws Exception {
            // GIVEN
            final String token = create(List.of("traffic"), PASSWORD).get("token").asString();
            for (int i = 0; i < 3; i++) {
                assertProblem(publicPost("view", Map.of("token", token, "password", "wrong password")), 403,
                        "forbidden");
            }

            // WHEN
            final HttpResponse<String> limited = publicPost("view", Map.of("token", token, "password", PASSWORD));

            // THEN
            assertProblem(limited, 429, "rate_limited");
            assertThat(limited.headers().firstValue("Retry-After")).isPresent();
        }

        @Test
        void shouldLimitReadsPerLink() throws Exception {
            // GIVEN
            final String token = create(List.of("traffic"), null).get("token").asString();
            for (int i = 0; i < 30; i++) {
                assertThat(publicPost("describe", Map.of("token", token)).statusCode()).isEqualTo(200);
            }

            // WHEN / THEN
            assertProblem(publicPost("view", Map.of("token", token)), 429, "rate_limited");
            final String other = create(List.of("traffic"), null).get("token").asString();
            assertThat(publicPost("describe", Map.of("token", other)).statusCode()).as("another link")
                    .isEqualTo(200);
        }
    }

    /** Three pageviews of two visitors today on {@link #site}, a signup of one of them, and an event of the other site. */
    private void events() {
        final JdbcTemplate events = new JdbcTemplate(clickHouse);
        final UUID id = UUID.fromString(site);
        StatsDataset.insert(events, id, "production", 1, today, "00:00", "pageview", "/", "", "", "DE",
                "desktop", "Firefox", "Linux", false, UUID.randomUUID());
        StatsDataset.insert(events, id, "production", 1, today, "00:00", "pageview", "/pricing", "", "", "DE",
                "desktop", "Firefox", "Linux", false, UUID.randomUUID());
        StatsDataset.insert(events, id, "production", 2, today, "00:00", "pageview", "/pricing", "", "", "FR",
                "mobile", "Safari", "iOS", false, UUID.randomUUID());
        StatsDataset.insert(events, id, "production", 2, today, "00:00", "signup", "/pricing", "", "", "FR",
                "mobile", "Safari", "iOS", false, UUID.randomUUID());
        StatsDataset.insert(events, UUID.fromString(otherSite), "production", 3, today, "00:00", "pageview",
                "/secret", "", "", "US", "desktop", "Chrome", "Windows", false, UUID.randomUUID());
    }

    private String site(final String name) throws IOException, InterruptedException {
        final HttpResponse<String> created = send("POST", "/api/v1/organizations/" + organization + "/sites", owner,
                JSON.writeValueAsString(Map.of("name", name, "timezone", "Europe/Berlin", "hostnames",
                        List.of("share-" + UUID.randomUUID().toString().substring(0, 8) + ".example.com"))));
        assertThat(created.statusCode()).as("status code of creating a site (%s)", created.body()).isEqualTo(201);
        return json(created).get("id").asString();
    }

    private String links() {
        return "/api/v1/sites/" + site + "/shared-links";
    }

    private JsonNode create(final List<String> sections, final @Nullable String password)
            throws IOException, InterruptedException {
        final Map<String, Object> input = new HashMap<>(Map.of("name", "Board", "sections", sections));
        if (password != null) {
            input.put("password", password);
        }
        final HttpResponse<String> created = send("POST", links(), owner, JSON.writeValueAsString(input));
        assertThat(created.statusCode()).as("status code of creating a link (%s)", created.body()).isEqualTo(201);
        return json(created);
    }

    private HttpResponse<String> publicPost(final String operation, final Map<String, Object> body)
            throws IOException, InterruptedException {
        final HttpRequest request = HttpRequest.newBuilder(
                        URI.create("http://localhost:" + port + "/api/v1/public/shared-dashboards/" + operation))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)))
                .build();
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        }
    }

    private static List<String> rows(final JsonNode breakdown) {
        final List<String> rows = new ArrayList<>();
        breakdown.get("rows").forEach(row -> rows.add(row.get("value").asString() + " "
                + row.get("visitors").asLong()));
        return rows;
    }

    private static byte[] sha256(final String token) throws Exception {
        return MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII));
    }

    private static List<String> pointers(final HttpResponse<String> response) {
        final List<String> pointers = new ArrayList<>();
        json(response).get("errors").forEach(error -> pointers.add(error.get("pointer").asString()));
        return pointers;
    }

    private static void assertProblem(final HttpResponse<String> response, final int status, final String code) {
        assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(status);
        assertThat(json(response).get("code").asString()).as("reason code").isEqualTo(code);
    }

    /** Registers a verified user with the test provider and returns an access token for them. */
    private static String signedUp(final String name) {
        final String subject = "user-" + UUID.randomUUID();
        IDP.userinfo(subject, Map.of("sub", subject, "email", subject + "@example.com", "email_verified", true,
                "name", name));
        return IDP.token(subject);
    }

    /** Signs up another user and makes them a member of {@link #organization} with the role. */
    private String member(final String role) throws IOException, InterruptedException {
        final String token = signedUp("Grace Hopper");
        final UUID user = UUID.fromString(json(send("GET", "/api/v1/me", token, null)).get("id").asString());
        jdbc.update("INSERT INTO memberships (organization_id, user_id, role) VALUES (?, ?, ?)", organization, user,
                role);
        return token;
    }

    private HttpResponse<String> send(final String method, final String path, final String token,
            final @Nullable String body) throws IOException, InterruptedException {
        final HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + token)
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body))
                .build();
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        }
    }

    private static JsonNode json(final HttpResponse<String> response) {
        return JSON.readTree(response.body());
    }
}
