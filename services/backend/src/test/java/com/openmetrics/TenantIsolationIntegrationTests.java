package com.openmetrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import com.openmetrics.identity.TestIdentityProvider;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;
import javax.net.ssl.SSLSession;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.yaml.snakeyaml.Yaml;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tenant isolation and credentials for every operation of {@code contracts/openapi.yaml} (docs/ARCHITECTURE.md
 * sections 10.2, 15.1 and 16): a user of another organization and a public tracking key must be refused, and
 * neither may change anything.
 *
 * <p>Each operation runs against fresh data: organization A (its owner and a site with two hostnames) and an
 * unrelated user B with their own personal organization. Then:
 * <ol>
 *   <li>B sends the request: {@code 403 forbidden} or {@code 404 not_found} as problem details with the request's
 *       {@code request_id}, for operations on A's organization or site. For operations on the caller's own account,
 *       B gets their own data and nothing of A's.</li>
 *   <li>A's site's tracking key is sent as the bearer token: {@code 401 unauthenticated}.</li>
 *   <li>B's secret API key with {@code stats:read} and {@code schemas:read} is sent: {@code 404 not_found} for the operations that accept API
 *       keys (the contract's {@code apiKey} scheme), {@code 401 unauthenticated} for all others. So is A's own key
 *       for the operations that do not accept keys.</li>
 *   <li>A's data is read back: unchanged by all of them.</li>
 *   <li>A's owner sends the same request and gets the contract's success status. This shows the refusals came from
 *       authorization, not from an invalid request. For the operations that accept API keys, A's key gets the same
 *       status.</li>
 * </ol>
 *
 * <p>{@link #CASES} must name every operation of the contract: {@link #shouldCoverEveryOperationOfTheContract()}
 * fails for a new operation until it gets a case here, so new endpoints are covered automatically.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TenantIsolationIntegrationTests extends AbstractIntegrationTest {

    private static final TestIdentityProvider IDP = new TestIdentityProvider();

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final Path CONTRACT = Path.of("../../contracts/openapi.yaml");

    private static final Set<String> METHODS = Set.of("get", "post", "put", "patch", "delete");

    private static final Pattern PATH_PARAMETER = Pattern.compile("\\{([a-z_]+)}");

    /** The token of no report email's link. */
    private static final String UNKNOWN_TOKEN = "unknown-token-of-no-report-email-link-at-all";

    /** A custom report's definition: visitors over the last 30 days. */
    private static final Map<String, Object> REPORT = Map.of("type", "totals", "metrics", List.of("visitors"),
            "range", Map.of("preset", "30d"), "chart", "number");

    /** What an operation acts on, which decides how another user must be answered. */
    private enum Scope {
        /** An organization or site in the path: another user is refused. */
        TENANT,
        /** The caller's own account: another user gets their own data, nothing of A's. */
        ACCOUNT
    }

    /**
     * How to call an operation.
     *
     * @param scope what the operation acts on
     * @param body a valid request body for A's owner, or {@code null}
     * @param ownerStatus the status every signed-in caller must get, or {@code null} for the contract's success
     *     status (for A's owner)
     * @param pending why the backend does not serve the operation yet (the issue), or {@code null} when it does. A
     *     pending operation must not be mapped by a controller and must answer 401 or 404; once it is served, this test fails until the
     *     case gives a valid request instead.
     * @param query the query string of a valid request, without {@code ?}, or {@code null}
     */
    private record Case(Scope scope, @Nullable Function<Fixture, String> body, @Nullable Integer ownerStatus,
            @Nullable String pending, @Nullable String query) {

        static Case tenant() {
            return new Case(Scope.TENANT, null, null, null, null);
        }

        static Case tenant(final Function<Fixture, String> body) {
            return new Case(Scope.TENANT, body, null, null, null);
        }

        static Case account() {
            return new Case(Scope.ACCOUNT, null, null, null, null);
        }

        static Case pending(final String issue) {
            return new Case(Scope.TENANT, null, null, issue, null);
        }

        Case withOwnerStatus(final int status) {
            return new Case(scope, body, status, pending, query);
        }

        Case withQuery(final String query) {
            return new Case(scope, body, ownerStatus, pending, query);
        }
    }

    /** Every operation of the contract, by operationId. */
    private static final Map<String, Case> CASES = Map.ofEntries(
            Map.entry("getMe", Case.account()),
            Map.entry("deleteMe", Case.account()),
            Map.entry("listOrganizations", Case.account()),
            Map.entry("getOrganization", Case.tenant()),
            Map.entry("listSites", Case.tenant()),
            Map.entry("createSite", Case.tenant(fixture -> json(Map.of("name", "Another site",
                    "timezone", "Europe/Berlin", "hostnames", List.of("another-" + fixture.suffix + ".example.com"))))),
            Map.entry("getSite", Case.tenant()),
            Map.entry("updateSite", Case.tenant(fixture -> json(Map.of("name", "Renamed")))),
            Map.entry("deleteSite", Case.tenant()),
            Map.entry("getSitePrivacy", Case.tenant()),
            Map.entry("updateSitePrivacy", Case.tenant(fixture -> json(Map.of("excluded_paths",
                    List.of("/admin/**"))))),
            Map.entry("listHostnames", Case.tenant()),
            Map.entry("addHostname", Case.tenant(fixture -> json(Map.of("hostname",
                    "added-" + fixture.suffix + ".example.com")))),
            Map.entry("removeHostname", Case.tenant()),
            Map.entry("listTrackingKeys", Case.tenant()),
            Map.entry("rotateTrackingKey", Case.tenant(fixture -> json(Map.of("previous_key_grace_hours", 24)))),
            Map.entry("createEnvironment", Case.tenant(fixture -> json(Map.of("name", "staging")))),
            Map.entry("listEnvironments", Case.tenant()),
            Map.entry("listDiagnostics", Case.tenant()),
            Map.entry("getDataQuality", Case.tenant()),
            Map.entry("listTrafficSpikes", Case.tenant()),
            Map.entry("listEvents", Case.tenant()),
            Map.entry("streamEvents", Case.tenant()),
            Map.entry("listApiKeys", Case.tenant()),
            Map.entry("createApiKey", Case.tenant(fixture -> json(Map.of("name", "Another key",
                    "scopes", List.of("stats:read"))))),
            Map.entry("rotateApiKey", Case.tenant(fixture -> json(Map.of("previous_key_grace_hours", 0)))),
            Map.entry("revokeApiKey", Case.tenant()),
            Map.entry("listAuditRecords", Case.tenant()),
            Map.entry("updateEnvironment", Case.tenant(fixture -> json(Map.of("validation_mode", "enforce")))),
            // The path's environment is production, which cannot be deleted; DataDeletionsApiIntegrationTests
            // deletes another one.
            Map.entry("deleteEnvironment", Case.tenant().withOwnerStatus(409)),
            Map.entry("getInstallation", Case.tenant()),
            Map.entry("getStatsAggregate", Case.tenant()),
            Map.entry("getStatsTimeseries", Case.tenant()),
            Map.entry("getStatsBreakdown", Case.tenant().withQuery("dimension=page")),
            Map.entry("getStatsEvents", Case.tenant()),
            Map.entry("getStatsPages", Case.tenant()),
            Map.entry("getStatsRealtime", Case.tenant()),
            Map.entry("getStatsLive", Case.tenant()),
            Map.entry("getStatsConversions", Case.tenant()),
            Map.entry("getStatsRevenue", Case.tenant()),
            Map.entry("listGoals", Case.tenant()),
            Map.entry("createGoal", Case.tenant(fixture -> json(Map.of("name", "Another goal", "type", "event",
                    "event_name", "another")))),
            Map.entry("updateGoal", Case.tenant(fixture -> json(Map.of("name", "Renamed goal", "type", "pageview",
                    "path", "/renamed")))),
            Map.entry("deleteGoal", Case.tenant()),
            Map.entry("listEventSchemas", Case.tenant()),
            Map.entry("createEventSchema", Case.tenant(fixture -> json(Map.of("event_name", "another",
                    "properties", List.of())))),
            Map.entry("getEventSchema", Case.tenant()),
            Map.entry("updateEventSchema", Case.tenant(fixture -> json(Map.of("properties",
                    List.of(Map.of("path", "plan", "type", "string")))))),
            Map.entry("deleteEventSchema", Case.tenant()),
            Map.entry("listEventSchemaVersions", Case.tenant()),
            Map.entry("getEventSchemaVersion", Case.tenant()),
            Map.entry("listObservedEvents", Case.tenant()),
            Map.entry("getObservedEvent", Case.tenant()),
            Map.entry("getStatsFunnel", Case.tenant()),
            Map.entry("listFunnels", Case.tenant()),
            Map.entry("createFunnel", Case.tenant(fixture -> json(Map.of("name", "Another funnel", "steps",
                    List.of(Map.of("type", "pageview", "path", "/"), Map.of("type", "event", "event_name", "b")))))),
            Map.entry("updateFunnel", Case.tenant(fixture -> json(Map.of("name", "Renamed funnel", "steps",
                    List.of(Map.of("type", "pageview", "path", "/r"), Map.of("type", "pageview", "path", "/s")))))),
            Map.entry("deleteFunnel", Case.tenant()),
            Map.entry("listReports", Case.tenant()),
            Map.entry("createReport", Case.tenant(fixture -> json(Map.of("name", "Another report",
                    "definition", REPORT)))),
            Map.entry("getReport", Case.tenant()),
            Map.entry("updateReport", Case.tenant(fixture -> json(Map.of("name", "Renamed report",
                    "definition", REPORT)))),
            Map.entry("deleteReport", Case.tenant()),
            Map.entry("getReportResults", Case.tenant()),
            Map.entry("previewReport", Case.tenant(fixture -> json(REPORT))),
            Map.entry("listReportSchedules", Case.tenant()),
            Map.entry("createReportSchedule", Case.tenant(fixture -> json(Map.of("standard_report", "overview",
                    "frequency", "weekly", "recipients", List.of(fixture.ownerEmail()))))),
            Map.entry("updateReportSchedule", Case.tenant(fixture -> json(Map.of("standard_report", "locations",
                    "frequency", "monthly", "recipients", List.of(fixture.ownerEmail()))))),
            Map.entry("deleteReportSchedule", Case.tenant()),
            // Public: the token in the body is the only authorization, so a token nobody has is 404 for everyone.
            Map.entry("confirmReportEmails", Case.tenant(fixture -> json(Map.of("token", UNKNOWN_TOKEN)))
                    .withOwnerStatus(404)),
            Map.entry("unsubscribeReportEmails", Case.tenant(fixture -> json(Map.of("token", UNKNOWN_TOKEN)))
                    .withOwnerStatus(404)),
            Map.entry("listSharedLinks", Case.tenant()),
            Map.entry("createSharedLink", Case.tenant(fixture -> json(Map.of("name", "Board",
                    "sections", List.of("traffic"))))),
            Map.entry("revokeSharedLink", Case.tenant()),
            // Public: the token in the body is the only authorization, so a token nobody has is 404 for everyone.
            Map.entry("describeSharedDashboard", Case.tenant(fixture -> json(Map.of("token", UNKNOWN_TOKEN)))
                    .withOwnerStatus(404)),
            Map.entry("viewSharedDashboard", Case.tenant(fixture -> json(Map.of("token", UNKNOWN_TOKEN)))
                    .withOwnerStatus(404)),
            Map.entry("listAnnotations", Case.tenant()),
            Map.entry("createAnnotation", Case.tenant(fixture -> json(Map.of("date", "2026-12-10",
                    "text", "Another annotation")))),
            Map.entry("updateAnnotation", Case.tenant(fixture -> json(Map.of("text", "Changed annotation")))),
            Map.entry("deleteAnnotation", Case.tenant()),
            Map.entry("listSegments", Case.tenant()),
            Map.entry("createSegment", Case.tenant(fixture -> json(Map.of("name", "Another segment",
                    "filters", List.of("country:is:AT"))))),
            Map.entry("deleteSegment", Case.tenant()),
            Map.entry("getUsage", Case.tenant()),
            Map.entry("getDeletionRequest", Case.tenant()),
            Map.entry("createDeletionRequest", Case.tenant(fixture -> json(Map.of("environment", "staging")))),
            Map.entry("listDeletionRequests", Case.tenant()),
            // This context has no object storage, so A's owner gets 409; ExportsIntegrationTests creates exports.
            Map.entry("createExport", Case.tenant(fixture -> json(Map.of("dataset", "events", "format", "csv",
                    "from", "2026-12-01", "to", "2026-12-02"))).withOwnerStatus(409)),
            Map.entry("listExports", Case.tenant()),
            Map.entry("getExport", Case.tenant()),
            Map.entry("deleteExport", Case.tenant()),
            Map.entry("createExportSchedule", Case.tenant(fixture -> json(Map.of("dataset", "events", "format", "csv",
                    "frequency", "weekly"))).withOwnerStatus(409)),
            Map.entry("listExportSchedules", Case.tenant()),
            Map.entry("deleteExportSchedule", Case.tenant()),
            Map.entry("createImport", Case.tenant(fixture -> json(Map.of("source", "csv", "file_name", "history.csv",
                    "size_bytes", 100))).withOwnerStatus(409)),
            Map.entry("listImports", Case.tenant()),
            Map.entry("getImport", Case.tenant()),
            Map.entry("startImport", Case.tenant().withOwnerStatus(409)),
            Map.entry("deleteImport", Case.tenant()));

    /** An operation of the contract. */
    private record Operation(String id, String method, String template, int successStatus, boolean acceptsApiKey) {
    }

    @DynamicPropertySource
    static void identityProvider(final DynamicPropertyRegistry registry) {
        registry.add("openmetrics.identity.issuer", () -> TestIdentityProvider.ISSUER);
        registry.add("openmetrics.identity.audience", () -> TestIdentityProvider.AUDIENCE);
        registry.add("openmetrics.identity.jwk-set-uri", () -> IDP.url() + "/jwks");
        registry.add("openmetrics.identity.userinfo-uri", () -> IDP.url() + "/userinfo");
    }

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping endpoints;

    @AfterAll
    void deleteUsersAndTheirData() {
        final List<UUID> users = jdbc.queryForList("SELECT id FROM users WHERE idp_issuer = ?", UUID.class,
                TestIdentityProvider.ISSUER);
        for (final UUID user : users) {
            jdbc.update("""
                    DELETE FROM jobs WHERE key IN (
                        SELECT prefix || r.id FROM deletion_requests r,
                            unnest(ARRAY['data-deletion-hide:', 'rollup-rebuild:']) AS prefix
                        WHERE r.requested_by = ?)
                    """, user);
            jdbc.update("""
                    DELETE FROM deletion_tasks WHERE request_id IN (SELECT id FROM deletion_requests WHERE requested_by = ?)
                    """, user);
            jdbc.update("DELETE FROM deletion_requests WHERE requested_by = ?", user);
            jdbc.update("DELETE FROM audit_log WHERE actor_id = ?", user);
            jdbc.update("""
                    DELETE FROM organizations WHERE id IN (SELECT organization_id FROM memberships WHERE user_id = ?)
                    """, user);
        }
        jdbc.update("DELETE FROM users WHERE idp_issuer = ?", TestIdentityProvider.ISSUER);
    }

    @Test
    void shouldCoverEveryOperationOfTheContract() throws IOException {
        // GIVEN
        final Set<String> inContract = new TreeSet<>(operations().stream().map(Operation::id).toList());

        // THEN
        assertThat(new TreeSet<>(CASES.keySet()))
                .as("operations with a case here; add a case for each new operation of contracts/openapi.yaml")
                .isEqualTo(inContract);
    }

    @TestFactory
    Stream<DynamicTest> shouldIsolateEveryOperation() throws IOException {
        return operations().stream()
                .filter(operation -> CASES.containsKey(operation.id()))
                .map(operation -> DynamicTest.dynamicTest(
                        operation.id() + " (" + operation.method() + " " + operation.template() + ")",
                        () -> check(operation, CASES.get(operation.id()))));
    }

    private void check(final Operation operation, final Case testCase) throws IOException, InterruptedException {
        // GIVEN
        final Fixture fixture = fixture();
        final String path = path(operation.template(), fixture)
                + (testCase.query() == null ? "" : "?" + testCase.query());
        final @Nullable String body = testCase.body() == null ? null : testCase.body().apply(fixture);
        final String label = operation.method() + " " + path;
        final String before = stateOf(fixture);

        if (testCase.pending() != null) {
            if (isServed(operation)) {
                fail("%s is served now: replace its pending case (%s) with a valid request", label,
                        testCase.pending());
            }
            for (final String token : List.of(fixture.other, fixture.trackingKey, fixture.otherStatsKey, fixture.owner)) {
                final HttpResponse<String> response = send(operation.method(), path, token, body);
                assertThat(response.statusCode()).as("status code of the pending %s", label).isIn(401, 404);
            }
            assertThat(stateOf(fixture)).as("A's data after %s", label).isEqualTo(before);
            return;
        }

        assertThat(isServed(operation)).as("%s is mapped by a controller", label).isTrue();

        // WHEN another organization's user sends the request
        final HttpResponse<String> byOther = send(operation.method(), path, fixture.other, body);

        // THEN
        if (testCase.scope() == Scope.TENANT) {
            assertRefused(byOther, label);
        } else {
            if (testCase.ownerStatus() != null) {
                assertThat(byOther.statusCode()).as("status code of %s by another user", label)
                        .isEqualTo(testCase.ownerStatus());
            } else {
                assertThat(byOther.statusCode()).as("status code of %s by another user", label).isLessThan(500);
            }
            assertThat(byOther.body()).as("response of %s by another user", label)
                    .doesNotContain(fixture.ownerId, fixture.ownerEmail, fixture.organization, fixture.site);
        }
        assertThat(stateOf(fixture)).as("A's data after %s by another user", label).isEqualTo(before);

        // WHEN the site's tracking key is sent as the bearer token
        final HttpResponse<String> byKey = send(operation.method(), path, fixture.trackingKey, body);

        // THEN
        assertThat(byKey.statusCode()).as("status code of %s with a tracking key", label).isEqualTo(401);
        assertThat(json(byKey).path("code").asString()).as("reason code of %s with a tracking key", label)
                .isEqualTo("unauthenticated");
        assertThat(json(byKey).path("request_id").asString()).as("request_id of %s with a tracking key", label)
                .isEqualTo(requestId(byKey));
        assertThat(stateOf(fixture)).as("A's data after %s with a tracking key", label).isEqualTo(before);

        // WHEN another organization's API key with the read scopes is sent, and A's own key where keys are not accepted
        final HttpResponse<String> byOtherApiKey = send(operation.method(), path, fixture.otherStatsKey, body);

        // THEN
        assertThat(byOtherApiKey.statusCode()).as("status code of %s with B's API key (%s)", label,
                byOtherApiKey.body()).isEqualTo(operation.acceptsApiKey() ? 404 : 401);
        assertThat(json(byOtherApiKey).path("code").asString()).as("reason code of %s with B's API key", label)
                .isEqualTo(operation.acceptsApiKey() ? "not_found" : "unauthenticated");
        if (!operation.acceptsApiKey()) {
            final HttpResponse<String> byOwnApiKey = send(operation.method(), path, fixture.statsKey, body);
            assertThat(byOwnApiKey.statusCode()).as("status code of %s with A's API key", label).isEqualTo(401);
        }
        assertThat(stateOf(fixture)).as("A's data after %s with API keys", label).isEqualTo(before);

        // WHEN A's owner sends the same request
        final HttpResponse<String> byOwner = send(operation.method(), path, fixture.owner, body);

        // THEN
        final int expected = testCase.ownerStatus() != null ? testCase.ownerStatus() : operation.successStatus();
        assertThat(byOwner.statusCode()).as("status code of %s by A's owner (%s)", label, byOwner.body())
                .isEqualTo(expected);
        if (operation.acceptsApiKey()) {
            final HttpResponse<String> byOwnApiKey = send(operation.method(), path, fixture.statsKey, body);
            assertThat(byOwnApiKey.statusCode()).as("status code of %s with A's API key (%s)", label,
                    byOwnApiKey.body()).isEqualTo(expected);
        }
    }

    private static void assertRefused(final HttpResponse<String> response, final String label) {
        assertThat(response.statusCode()).as("status code of %s by another user (%s)", label, response.body())
                .isIn(403, 404);
        assertThat(response.headers().firstValue("Content-Type")).as("content type of %s", label)
                .hasValue("application/problem+json");
        final JsonNode problem = json(response);
        assertThat(problem.path("code").asString()).as("reason code of %s by another user", label)
                .isEqualTo(response.statusCode() == 403 ? "forbidden" : "not_found");
        assertThat(problem.path("request_id").asString()).as("request_id of %s by another user", label)
                .isEqualTo(requestId(response));
    }

    /** Whether a controller maps the operation's method and path template. */
    private boolean isServed(final Operation operation) {
        final Pattern variable = Pattern.compile("\\{[^}]+}");
        final String template = variable.matcher(operation.template()).replaceAll("{}");
        return endpoints.getHandlerMethods().keySet().stream().anyMatch(mapping ->
                mapping.getMethodsCondition().getMethods().contains(RequestMethod.valueOf(operation.method()))
                        && mapping.getPatternValues().stream().anyMatch(pattern ->
                                variable.matcher(pattern).replaceAll("{}").equals(template)));
    }

    /** Everything of organization A that an operation could change, as A's owner reads it. */
    private String stateOf(final Fixture fixture) throws IOException, InterruptedException {
        final StringBuilder state = new StringBuilder();
        for (final String path : List.of(
                "/api/v1/organizations/" + fixture.organization,
                "/api/v1/organizations/" + fixture.organization + "/sites",
                "/api/v1/organizations/" + fixture.organization + "/api-keys",
                "/api/v1/sites/" + fixture.site + "/hostnames",
                "/api/v1/sites/" + fixture.site + "/tracking-keys",
                "/api/v1/sites/" + fixture.site + "/environments",
                "/api/v1/sites/" + fixture.site + "/segments",
                "/api/v1/sites/" + fixture.site + "/goals",
                "/api/v1/sites/" + fixture.site + "/funnels",
                "/api/v1/sites/" + fixture.site + "/reports",
                "/api/v1/sites/" + fixture.site + "/report-schedules",
                "/api/v1/sites/" + fixture.site + "/shared-links",
                "/api/v1/sites/" + fixture.site + "/event-schemas")) {
            final HttpResponse<String> response = send("GET", path, fixture.owner, null);
            state.append(path).append(' ').append(response.statusCode()).append(' ').append(response.body()).append('\n');
        }
        return state.toString();
    }

    /**
     * Organization A with its owner, a site with two hostnames, its tracking key, a saved segment, a goal, a funnel,
     * a custom report with a schedule, a shared link and the event schema of {@code signup}, the deletion request of a second site, an API key, and an unrelated user.
     */
    private record Fixture(String owner, String ownerId, String ownerEmail, String organization, String site,
            String hostname, String trackingKey, String segment, String annotation, String goal, String funnel,
            String report, String reportSchedule, String sharedLink, String deletionRequest, String export, String exportSchedule, String importJob, String apiKey, String statsKey, String other, String otherStatsKey,
            String suffix) {
    }

    private Fixture fixture() throws IOException, InterruptedException {
        final String suffix = UUID.randomUUID().toString().substring(0, 8);
        final String ownerSubject = "owner-" + UUID.randomUUID();
        final String owner = signedUp(ownerSubject, "Ada Lovelace");
        final JsonNode me = json(send("GET", "/api/v1/me", owner, null));
        final String organization = json(send("GET", "/api/v1/organizations", owner, null))
                .get("data").get(0).get("id").asString();
        final String hostname = "site-" + suffix + ".example.com";
        final HttpResponse<String> created = send("POST", "/api/v1/organizations/" + organization + "/sites", owner,
                json(Map.of("name", "Shop", "timezone", "Europe/Berlin", "hostnames", List.of(hostname, "www." + hostname))));
        assertThat(created.statusCode()).as("status code of creating A's site (%s)", created.body()).isEqualTo(201);
        final String site = json(created).get("id").asString();
        final String trackingKey = json(send("GET", "/api/v1/sites/" + site + "/tracking-keys", owner, null))
                .get("data").get(0).get("key").asString();
        final HttpResponse<String> segment = send("POST", "/api/v1/sites/" + site + "/segments", owner,
                json(Map.of("name", "Germany", "filters", List.of("country:is:DE"))));
        assertThat(segment.statusCode()).as("status code of saving A's segment (%s)", segment.body()).isEqualTo(201);
        final HttpResponse<String> annotation = send("POST", "/api/v1/sites/" + site + "/annotations", owner,
                json(Map.of("date", "2026-12-09", "text", "Release")));
        assertThat(annotation.statusCode()).as("status code of adding A's annotation (%s)", annotation.body())
                .isEqualTo(201);
        final HttpResponse<String> goal = send("POST", "/api/v1/sites/" + site + "/goals", owner,
                json(Map.of("name", "Signup", "type", "event", "event_name", "signup")));
        assertThat(goal.statusCode()).as("status code of creating A's goal (%s)", goal.body()).isEqualTo(201);
        final HttpResponse<String> funnel = send("POST", "/api/v1/sites/" + site + "/funnels", owner,
                json(Map.of("name", "Signup", "steps", List.of(Map.of("type", "pageview", "path", "/"),
                        Map.of("type", "event", "event_name", "signup")))));
        assertThat(funnel.statusCode()).as("status code of creating A's funnel (%s)", funnel.body()).isEqualTo(201);
        final HttpResponse<String> report = send("POST", "/api/v1/sites/" + site + "/reports", owner,
                json(Map.of("name", "Visitors", "definition", REPORT)));
        assertThat(report.statusCode()).as("status code of saving A's report (%s)", report.body()).isEqualTo(201);
        final String reportSchedule = jdbc.queryForObject("""
                INSERT INTO report_schedules (site_id, standard_report, frequency, next_run_at)
                VALUES (?::uuid, 'overview', 'weekly', now() + interval '7 days') RETURNING id::text""",
                String.class, site);
        final String sharedLink = jdbc.queryForObject("""
                INSERT INTO shared_links (site_id, name, token_hash, sections)
                VALUES (?::uuid, 'Board', sha256(gen_random_uuid()::text::bytea), ARRAY['traffic']) RETURNING id::text""",
                String.class, site);
        final HttpResponse<String> schema = send("POST", "/api/v1/sites/" + site + "/event-schemas", owner,
                json(Map.of("event_name", "signup", "properties", List.of(Map.of("path", "plan", "type", "string",
                        "required", true, "allowed_values", List.of("free", "pro"))))));
        assertThat(schema.statusCode()).as("status code of creating A's event schema (%s)", schema.body())
                .isEqualTo(201);
        // A signup observed in A's production environment, as ingest records it.
        jdbc.update("""
                INSERT INTO observed_event_names (environment_id, event_name)
                SELECT id, 'signup' FROM environments WHERE site_id = ?::uuid AND name = 'production'
                """, site);
        final String deleted = json(send("POST", "/api/v1/organizations/" + organization + "/sites", owner,
                json(Map.of("name", "Old shop", "timezone", "UTC", "hostnames", List.of("old-" + hostname)))))
                .get("id").asString();
        final String deletionRequest = json(send("DELETE", "/api/v1/sites/" + deleted, owner, null)).get("id").asString();
        // A queued export of A's site, as the API stores it.
        final String export = jdbc.queryForObject("""
                INSERT INTO export_jobs (organization_id, site_id, dataset, format, from_date, to_date)
                VALUES (?::uuid, ?::uuid, 'events', 'csv', '2026-12-01', '2026-12-02') RETURNING id::text""",
                String.class, organization, site);
        final String exportSchedule = jdbc.queryForObject("""
                INSERT INTO export_schedules (organization_id, site_id, dataset, format, frequency, next_run_at)
                VALUES (?::uuid, ?::uuid, 'events', 'csv', 'weekly', now() + interval '7 days') RETURNING id::text""",
                String.class, organization, site);
        final String importJob = jdbc.queryForObject("""
                INSERT INTO import_jobs (organization_id, site_id, source, environment, file_name, size_bytes,
                                         upload_expires_at)
                VALUES (?::uuid, ?::uuid, 'csv', 'production', 'history.csv', 100, now() + interval '1 hour')
                RETURNING id::text""", String.class, organization, site);
        final HttpResponse<String> apiKey = send("POST", "/api/v1/organizations/" + organization + "/api-keys", owner,
                json(Map.of("name", "Checkout", "scopes", List.of("events:write"))));
        assertThat(apiKey.statusCode()).as("status code of creating A's API key (%s)", apiKey.body()).isEqualTo(201);
        final String statsKey = secret(owner, organization);
        final String other = signedUp("other-" + UUID.randomUUID(), "Grace Hopper");
        // Signs B up, so B has a profile and a personal organization of their own.
        assertThat(send("GET", "/api/v1/me", other, null).statusCode()).as("status code of B's profile").isEqualTo(200);
        final String otherStatsKey = secret(other, json(send("GET", "/api/v1/organizations", other, null))
                .get("data").get(0).get("id").asString());
        return new Fixture(owner, me.get("id").asString(), me.get("email").asString(), organization, site,
                hostname, trackingKey, json(segment).get("id").asString(),
                json(annotation).get("id").asString(), json(goal).get("id").asString(),
                json(funnel).get("id").asString(), json(report).get("id").asString(), reportSchedule, sharedLink, deletionRequest, export, exportSchedule, importJob, json(apiKey).get("api_key").get("id").asString(),
                statsKey, other, otherStatsKey, suffix);
    }

    /** Creates an API key with {@code stats:read} and {@code schemas:read} in the organization and returns its secret. */
    private String secret(final String owner, final String organization) throws IOException, InterruptedException {
        final HttpResponse<String> created = send("POST", "/api/v1/organizations/" + organization + "/api-keys",
                owner, json(Map.of("name", "Reporting", "scopes", List.of("stats:read", "schemas:read"))));
        assertThat(created.statusCode()).as("status code of creating a read key (%s)", created.body())
                .isEqualTo(201);
        return json(created).get("secret").asString();
    }

    private static String path(final String template, final Fixture fixture) {
        return PATH_PARAMETER.matcher(template).replaceAll(parameter -> switch (parameter.group(1)) {
            case "organization_id" -> fixture.organization;
            case "site_id" -> fixture.site;
            case "environment" -> "production";
            // The second hostname, so A's owner may remove it.
            case "hostname" -> "www." + fixture.hostname;
            case "segment_id" -> fixture.segment;
            case "annotation_id" -> fixture.annotation;
            case "goal_id" -> fixture.goal;
            case "funnel_id" -> fixture.funnel;
            case "report_id" -> fixture.report;
            case "report_schedule_id" -> fixture.reportSchedule;
            case "shared_link_id" -> fixture.sharedLink;
            case "event_name" -> "signup";
            case "version" -> "1";
            case "deletion_request_id" -> fixture.deletionRequest;
            case "export_id" -> fixture.export;
            case "export_schedule_id" -> fixture.exportSchedule;
            case "import_id" -> fixture.importJob;
            case "api_key_id" -> fixture.apiKey;
            default -> UUID.randomUUID().toString();
        });
    }

    /** The operations under {@code /api/v1/} of the contract, with the status of their success response. */
    @SuppressWarnings("unchecked")
    private static List<Operation> operations() throws IOException {
        final Map<String, Object> contract;
        try (InputStream in = Files.newInputStream(CONTRACT)) {
            contract = new Yaml().load(in);
        }
        final Map<String, Map<String, Object>> paths = (Map<String, Map<String, Object>>) contract.get("paths");
        final List<Operation> operations = new ArrayList<>();
        paths.forEach((template, item) -> {
            if (!template.startsWith("/api/v1/")) {
                return;
            }
            item.forEach((method, value) -> {
                if (!METHODS.contains(method)) {
                    return;
                }
                final Map<String, Object> operation = (Map<String, Object>) value;
                final Map<Object, Object> responses = (Map<Object, Object>) operation.get("responses");
                final int success = responses.keySet().stream().map(String::valueOf)
                        .filter(status -> status.startsWith("2")).mapToInt(Integer::parseInt).min()
                        .orElseThrow(() -> new IllegalStateException("no success response for " + method + " " + template));
                final List<Map<String, Object>> security = (List<Map<String, Object>>) operation.get("security");
                final boolean acceptsApiKey = security != null
                        && security.stream().anyMatch(requirement -> requirement.containsKey("apiKey"));
                operations.add(new Operation((String) operation.get("operationId"), method.toUpperCase(), template,
                        success, acceptsApiKey));
            });
        });
        return operations;
    }

    /** Registers a verified user with the test provider and returns an access token for them. */
    private static String signedUp(final String subject, final String name) {
        IDP.userinfo(subject, Map.of("sub", subject, "email", subject + "@example.com", "email_verified", true,
                "name", name));
        return IDP.token(subject);
    }

    private HttpResponse<String> send(final String method, final String path, final String token,
            final @Nullable String body) throws IOException, InterruptedException {
        final HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + token)
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body))
                .build();
        try (HttpClient client = HttpClient.newHttpClient()) {
            final HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream in = response.body()) {
                // A stream of server-sent events stays open: read its first line, then let it go.
                final boolean stream = response.headers().firstValue("Content-Type")
                        .filter(type -> type.startsWith("text/event-stream")).isPresent();
                final String text = stream
                        ? new java.io.BufferedReader(new java.io.InputStreamReader(in, StandardCharsets.UTF_8)).readLine()
                        : new String(in.readAllBytes(), StandardCharsets.UTF_8);
                return new StringResponse(response, text == null ? "" : text);
            }
        }
    }

    /** A response with its body read as text. */
    private record StringResponse(HttpResponse<InputStream> response, String body) implements HttpResponse<String> {

        @Override
        public int statusCode() {
            return response.statusCode();
        }

        @Override
        public HttpRequest request() {
            return response.request();
        }

        @Override
        public Optional<HttpResponse<String>> previousResponse() {
            return Optional.empty();
        }

        @Override
        public HttpHeaders headers() {
            return response.headers();
        }

        @Override
        public Optional<SSLSession> sslSession() {
            return response.sslSession();
        }

        @Override
        public URI uri() {
            return response.uri();
        }

        @Override
        public HttpClient.Version version() {
            return response.version();
        }
    }

    private static String requestId(final HttpResponse<String> response) {
        return response.headers().firstValue(RequestIds.HEADER).orElse("<no " + RequestIds.HEADER + " header>");
    }

    private static JsonNode json(final HttpResponse<String> response) {
        return response.body().isBlank() ? JSON.missingNode() : JSON.readTree(response.body());
    }

    private static String json(final Object value) {
        return JSON.writeValueAsString(value);
    }
}
