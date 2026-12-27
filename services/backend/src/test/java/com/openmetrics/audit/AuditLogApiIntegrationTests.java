package com.openmetrics.audit;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.identity.TestIdentityProvider;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code listAuditRecords} end to end: owners and admins read their organization's records newest first, with the
 * actor's name, filters and cursor pagination; viewers are refused. That other organizations cannot read them is
 * checked by {@code TenantIsolationIntegrationTests}.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class AuditLogApiIntegrationTests extends AbstractIntegrationTest {

    private static final TestIdentityProvider IDP = new TestIdentityProvider();

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @DynamicPropertySource
    static void properties(final DynamicPropertyRegistry registry) {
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
    private AuditLog auditLog;

    @Autowired
    private TransactionTemplate transactions;

    private String owner;

    private UUID ownerId;

    private UUID organization;

    private String path;

    /** An organization the owner is not a member of. */
    private final UUID foreign = UUID.randomUUID();

    @BeforeEach
    void signUpOwner() throws IOException, InterruptedException {
        owner = signedUp("Ada Lovelace");
        ownerId = UUID.fromString(json(send("/api/v1/me", owner)).get("id").asString());
        organization = UUID.fromString(json(send("/api/v1/organizations", owner)).get("data").get(0).get("id")
                .asString());
        path = "/api/v1/organizations/" + organization + "/audit-log";
    }

    @AfterEach
    void deleteUsersAndTheirData() {
        final List<UUID> users = jdbc.queryForList("SELECT id FROM users WHERE idp_issuer = ?", UUID.class,
                TestIdentityProvider.ISSUER);
        for (final UUID user : users) {
            jdbc.update("""
                    DELETE FROM audit_log WHERE organization_id IN (SELECT organization_id FROM memberships
                                                                    WHERE user_id = ?)""", user);
            jdbc.update("""
                    DELETE FROM organizations WHERE id IN (SELECT organization_id FROM memberships WHERE user_id = ?)
                    """, user);
        }
        jdbc.update("DELETE FROM users WHERE idp_issuer = ?", TestIdentityProvider.ISSUER);
        jdbc.update("DELETE FROM audit_log WHERE organization_id = ?", foreign);
    }

    @Test
    void shouldListTheOrganizationsRecordsNewestFirstWithTheActorsName() throws IOException, InterruptedException {
        // GIVEN
        final UUID site = UUID.randomUUID();
        record(Actor.user(ownerId), "site.retention_changed", Target.of(organization, "site", site),
                Map.of("from", "24", "to", "6"));
        record(Actor.system(), "export.succeeded", Target.of(organization, "export", UUID.randomUUID()),
                Map.of("rows", "12"));
        record(Actor.user(ownerId), "site.created", Target.of(foreign, "site", site), Map.of());

        // WHEN
        final HttpResponse<String> response = send(path, owner);

        // THEN only this organization's records, newest first
        assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(200);
        final JsonNode data = json(response).get("data");
        assertThat(actions(data)).containsExactly("export.succeeded", "site.retention_changed");
        assertThat(data.get(0).get("actor").get("type").asString()).isEqualTo("system");
        assertThat(data.get(0).get("actor").get("name").isNull()).isTrue();
        final JsonNode retention = data.get(1);
        assertThat(retention.get("actor").get("id").asString()).isEqualTo(ownerId.toString());
        assertThat(retention.get("actor").get("name").asString()).isEqualTo("Ada Lovelace");
        assertThat(retention.get("target").get("type").asString()).isEqualTo("site");
        assertThat(retention.get("target").get("id").asString()).isEqualTo(site.toString());
        assertThat(retention.get("details").get("to").asString()).isEqualTo("6");
        assertThat(json(response).get("next_cursor").isNull()).isTrue();
    }

    @Test
    void shouldFilterByActionOrItsFirstPartTargetActorAndTime() throws IOException, InterruptedException {
        // GIVEN
        final UUID export = UUID.randomUUID();
        record(Actor.user(ownerId), "export.requested", Target.of(organization, "site", UUID.randomUUID()), Map.of());
        record(Actor.system(), "export.succeeded", Target.of(organization, "export", export), Map.of());
        record(Actor.user(ownerId), "export_schedule.created", Target.of(organization, "site", UUID.randomUUID()),
                Map.of());
        record(Actor.user(ownerId), "api_key.created", Target.of(organization, "api_key", UUID.randomUUID()),
                Map.of());
        final Instant before = jdbc.queryForObject("SELECT max(occurred_at) FROM audit_log WHERE organization_id = ?",
                Timestamp.class, organization).toInstant();

        // WHEN / THEN
        assertThat(actions(list("action=export"))).as("first part, not export_schedule")
                .containsExactly("export.succeeded", "export.requested");
        assertThat(actions(list("action=export.succeeded"))).containsExactly("export.succeeded");
        assertThat(actions(list("target_type=api_key"))).containsExactly("api_key.created");
        assertThat(actions(list("target_id=" + export))).containsExactly("export.succeeded");
        assertThat(actions(list("actor_id=" + ownerId)))
                .containsExactly("api_key.created", "export_schedule.created", "export.requested");
        assertThat(actions(list("from=" + query(before.plusMillis(1).toString())))).isEmpty();
        assertThat(actions(list("to=" + query(before.plusMillis(1).toString())))).hasSize(4);
    }

    @Test
    void shouldPageWithTheCursor() throws IOException, InterruptedException {
        // GIVEN
        for (int i = 0; i < 5; i++) {
            record(Actor.user(ownerId), "annotation.created", Target.of(organization, "annotation", UUID.randomUUID()),
                    Map.of("n", Integer.toString(i)));
        }

        // WHEN
        final List<String> seen = new ArrayList<>();
        String cursor = null;
        int pages = 0;
        do {
            final JsonNode page = json(send(path + "?limit=2" + (cursor == null ? "" : "&cursor=" + query(cursor)),
                    owner));
            page.get("data").forEach(item -> seen.add(item.get("details").get("n").asString()));
            cursor = page.get("next_cursor").isNull() ? null : page.get("next_cursor").asString();
            pages++;
        } while (cursor != null);

        // THEN
        assertThat(pages).isEqualTo(3);
        assertThat(seen).containsExactly("4", "3", "2", "1", "0");
    }

    @Test
    void shouldLetAdminsReadAndRefuseViewers() throws IOException, InterruptedException {
        // GIVEN
        final String admin = member("admin");
        final String viewer = member("viewer");

        // WHEN
        final HttpResponse<String> asAdmin = send(path, admin);
        final HttpResponse<String> asViewer = send(path, viewer);

        // THEN
        assertThat(asAdmin.statusCode()).as("admin (%s)", asAdmin.body()).isEqualTo(200);
        assertThat(asViewer.statusCode()).as("viewer (%s)", asViewer.body()).isEqualTo(403);
        assertThat(json(asViewer).get("code").asString()).isEqualTo("forbidden");
    }

    @Test
    void shouldRefuseAnEmptyTimeRangeAndAMalformedAction() throws IOException, InterruptedException {
        // WHEN
        final HttpResponse<String> reversed = send(path + "?from=" + query("2026-12-02T00:00:00Z") + "&to="
                + query("2026-12-01T00:00:00Z"), owner);
        final HttpResponse<String> malformed = send(path + "?action=Export.", owner);

        // THEN
        assertThat(reversed.statusCode()).as("reversed (%s)", reversed.body()).isEqualTo(422);
        assertThat(json(reversed).get("errors").get(0).get("pointer").asString()).isEqualTo("#/query/to");
        assertThat(malformed.statusCode()).as("malformed (%s)", malformed.body()).isIn(400, 422);
    }

    private void record(final Actor actor, final String action, final Target target,
            final Map<String, String> details) {
        transactions.executeWithoutResult(status -> auditLog.record(actor, action, target, details));
    }

    private JsonNode list(final String query) throws IOException, InterruptedException {
        final HttpResponse<String> response = send(path + "?" + query, owner);
        assertThat(response.statusCode()).as("%s (%s)", query, response.body()).isEqualTo(200);
        return json(response).get("data");
    }

    private static List<String> actions(final JsonNode data) {
        final List<String> actions = new ArrayList<>();
        data.forEach(item -> actions.add(item.get("action").asString()));
        return actions;
    }

    private static String query(final String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static String signedUp(final String name) {
        final String subject = "user-" + UUID.randomUUID();
        IDP.userinfo(subject, Map.of("sub", subject, "email", subject + "@example.com", "email_verified", true,
                "name", name));
        return IDP.token(subject);
    }

    /** Signs up another user and makes them a member of {@link #organization} with the role. */
    private String member(final String role) throws IOException, InterruptedException {
        final String token = signedUp("Grace Hopper");
        final UUID user = UUID.fromString(json(send("/api/v1/me", token)).get("id").asString());
        jdbc.update("INSERT INTO memberships (organization_id, user_id, role) VALUES (?, ?, ?)", organization, user,
                role);
        return token;
    }

    private HttpResponse<String> send(final String requestPath, final @Nullable String token)
            throws IOException, InterruptedException {
        final HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + requestPath))
                .GET();
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        }
    }

    private static JsonNode json(final HttpResponse<String> response) {
        return JSON.readTree(response.body());
    }
}
