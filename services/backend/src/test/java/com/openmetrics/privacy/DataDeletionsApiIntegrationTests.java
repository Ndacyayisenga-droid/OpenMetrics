package com.openmetrics.privacy;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.ValidationFailedAssertions;
import com.openmetrics.identity.TestIdentityProvider;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The data deletion endpoints end to end ({@code POST} and {@code GET /api/v1/sites/{site_id}/deletion-requests}):
 * signed-in users of a {@link TestIdentityProvider}, their personal organizations and PostgreSQL. Covers the
 * {@code 202} with its {@code Location}, reading the request back, paging, the field errors, the roles and the limit of
 * open requests. What a data deletion deletes is covered by {@link DataDeletionIntegrationTests}.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class DataDeletionsApiIntegrationTests extends AbstractIntegrationTest {

    private static final TestIdentityProvider IDP = new TestIdentityProvider();

    private static final JsonMapper JSON = JsonMapper.builder().build();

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

    private String owner;

    private UUID organization;

    private String site;

    @BeforeEach
    void signUpOwnerWithASite() throws IOException, InterruptedException {
        owner = signedUp("Ada Lovelace");
        organization = UUID.fromString(json(send("GET", "/api/v1/organizations", owner, null))
                .get("data").get(0).get("id").asString());
        final HttpResponse<String> created = send("POST", "/api/v1/organizations/" + organization + "/sites", owner,
                JSON.writeValueAsString(Map.of("name", "Shop", "timezone", "Europe/Berlin", "hostnames",
                        List.of("shop-" + UUID.randomUUID() + ".example.com"))));
        assertThat(created.statusCode()).as("site created").isEqualTo(201);
        site = json(created).get("id").asString();
    }

    @AfterEach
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
    void shouldAcceptADataDeletionAndShowItsProgress() throws IOException, InterruptedException {
        // WHEN
        final HttpResponse<String> response = create(owner, Map.of("environment", "production", "from", "2026-12-10",
                "to", "2026-12-11", "event_name", "signup", "property", Map.of("path", "email",
                        "value", "ada@example.com")));

        // THEN
        assertThat(response.statusCode()).as("status code").isEqualTo(202);
        final JsonNode body = json(response);
        final String id = body.get("id").asString();
        assertThat(response.headers().firstValue("Location")).hasValue("/api/v1/deletion-requests/" + id);
        assertThat(body.get("scope").asString()).isEqualTo("data");
        assertThat(body.get("site_id").asString()).isEqualTo(site);
        assertThat(body.get("status").asString()).isEqualTo("requested");
        assertThat(body.get("criteria")).isEqualTo(JSON.readTree("""
                {"environment": "production", "from": "2026-12-10", "to": "2026-12-11", "event_name": "signup",
                 "property": {"path": "email", "value": "ada@example.com"}}"""));
        // AND it can be read back and is listed
        assertThat(json(send("GET", "/api/v1/deletion-requests/" + id, owner, null))).isEqualTo(body);
        final JsonNode page = json(send("GET", "/api/v1/sites/" + site + "/deletion-requests", owner, null));
        assertThat(page.get("data").get(0)).isEqualTo(body);
        assertThat(page.get("next_cursor").isNull()).isTrue();
        // AND a site deletion's request has no criteria
        final JsonNode siteDeletion = json(send("DELETE", "/api/v1/sites/" + site, owner, null));
        assertThat(siteDeletion.get("criteria").isNull()).as("criteria of a site deletion").isTrue();
    }

    @Test
    void shouldListNewestFirstInPages() throws IOException, InterruptedException {
        // GIVEN three data deletions
        final List<String> ids = new ArrayList<>();
        for (final String environment : List.of("a", "b", "c")) {
            ids.add(json(create(owner, Map.of("environment", environment))).get("id").asString());
        }

        // WHEN
        final JsonNode first = json(send("GET", "/api/v1/sites/" + site + "/deletion-requests?limit=2", owner, null));
        final JsonNode second = json(send("GET", "/api/v1/sites/" + site + "/deletion-requests?limit=2&cursor="
                + first.get("next_cursor").asString(), owner, null));

        // THEN
        assertThat(List.of(first.get("data").get(0).get("id").asString(), first.get("data").get(1).get("id").asString(),
                second.get("data").get(0).get("id").asString())).containsExactly(ids.get(2), ids.get(1), ids.get(0));
        assertThat(second.get("next_cursor").isNull()).isTrue();
    }

    @Test
    void shouldRefuseInvalidCriteriaWithFieldErrors() throws IOException, InterruptedException {
        assertFieldError(create(owner, Map.of()), "", "required");
        assertFieldError(create(owner, Map.of("from", "2026-12-11", "to", "2026-12-10")), "/to", "out_of_range");
        assertFieldError(create(owner, Map.of("property", Map.of("path", "email"))), "/property/value", "required");
        assertFieldError(create(owner, Map.of("property", Map.of("path", "email", "value", ""))), "/property/value",
                null);
        assertFieldError(create(owner, Map.of("environment", "Production!")), "/environment", null);
        assertFieldError(create(owner, Map.of("event_name", "a b")), "/event_name", null);
        assertFieldError(create(owner, Map.of("property", Map.of("path", "1email", "value", "x"))), "/property/path",
                null);
        assertFieldError(create(owner, Map.of("environment", "production", "site", "all")), "/site", "unknown_member");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM deletion_requests WHERE site_id = ?::uuid", Integer.class,
                site)).as("requests recorded").isZero();
    }

    @Test
    void shouldLetOnlyOwnersAndAdminsDeleteAndEveryMemberRead() throws IOException, InterruptedException {
        // GIVEN
        final String admin = member("admin");
        final String viewer = member("viewer");
        final String stranger = signedUp("Mallory");

        // THEN
        assertThat(create(admin, Map.of("environment", "staging")).statusCode()).as("admin").isEqualTo(202);
        assertProblem(create(viewer, Map.of("environment", "staging")), 403, "forbidden");
        assertProblem(create(stranger, Map.of("environment", "staging")), 404, "not_found");
        assertProblem(create(owner, Map.of("environment", "staging"), UUID.randomUUID().toString()), 404, "not_found");
        assertThat(send("GET", "/api/v1/sites/" + site + "/deletion-requests", viewer, null).statusCode())
                .as("viewer reads").isEqualTo(200);
        assertProblem(send("GET", "/api/v1/sites/" + site + "/deletion-requests", stranger, null), 404, "not_found");
    }

    @Test
    void shouldRefuseMoreThanTwentyOpenDataDeletionsAndDeletedSites() throws IOException, InterruptedException {
        // GIVEN 20 open data deletions
        for (int i = 0; i < DataDeletions.MAX_OPEN; i++) {
            assertThat(create(owner, Map.of("environment", "env" + i)).statusCode()).isEqualTo(202);
        }

        // THEN
        assertProblem(create(owner, Map.of("environment", "one-more")), 409, "conflict");

        // WHEN the site is deleted
        send("DELETE", "/api/v1/sites/" + site, owner, null);

        // THEN
        assertProblem(create(owner, Map.of("environment", "staging")), 404, "not_found");
        assertProblem(send("GET", "/api/v1/sites/" + site + "/deletion-requests", owner, null), 404, "not_found");
    }

    @Test
    void shouldDeleteAnEnvironmentWithItsKeyAndRequestTheDeletionOfItsData() throws IOException, InterruptedException {
        // GIVEN a staging environment
        assertThat(addEnvironment("staging").statusCode()).as("environment created").isEqualTo(201);

        // WHEN
        final HttpResponse<String> response = send("DELETE", "/api/v1/sites/" + site + "/environments/staging", owner,
                null);

        // THEN the environment and its key are gone, and its data deletion is requested
        assertThat(response.statusCode()).as("status code of %s", response.body()).isEqualTo(202);
        final JsonNode body = json(response);
        final String id = body.get("id").asString();
        assertThat(response.headers().firstValue("Location")).hasValue("/api/v1/deletion-requests/" + id);
        assertThat(body.get("scope").asString()).isEqualTo("data");
        assertThat(body.get("criteria")).isEqualTo(JSON.readTree("{\"environment\": \"staging\"}"));
        final JsonNode environments = json(send("GET", "/api/v1/sites/" + site + "/environments", owner, null));
        final List<String> names = new ArrayList<>();
        environments.get("data").forEach(environment -> names.add(environment.get("name").asString()));
        assertThat(names).containsExactly("production");
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM tracking_keys k JOIN environments e ON e.id = k.environment_id
                WHERE e.site_id = ?::uuid AND e.name = 'staging'
                """, Integer.class, site)).as("staging's keys").isZero();
        // AND events received in the next minutes, with a key ingest still has in memory, are deleted too
        assertThat(jdbc.queryForObject("""
                SELECT received_before - requested_at FROM deletion_requests WHERE id = ?::uuid AND deletes_environment
                """, String.class, id)).isEqualTo("00:05:00");
        assertThat(jdbc.queryForObject("""
                SELECT j.run_at = r.received_before FROM jobs j JOIN deletion_requests r ON r.id = ?::uuid
                WHERE j.key = 'data-deletion-hide:' || r.id
                """, Boolean.class, id)).as("hiding job runs at the cutoff").isTrue();
        assertThat(jdbc.queryForList("SELECT action FROM audit_log WHERE target_id = ?::uuid ORDER BY id",
                String.class, site)).contains("environment.deleted");

        // WHEN staging is created again before its data is hidden
        // THEN
        assertProblem(addEnvironment("staging"), 409, "conflict");

        // WHEN its data is hidden
        jdbc.update("UPDATE deletion_requests SET hidden_at = now() WHERE id = ?::uuid", id);

        // THEN
        assertThat(addEnvironment("staging").statusCode()).as("created again").isEqualTo(201);
    }

    @Test
    void shouldKeepProductionAndUnknownEnvironmentsAndRefuseViewers() throws IOException, InterruptedException {
        // GIVEN
        assertThat(addEnvironment("staging").statusCode()).isEqualTo(201);
        final String viewer = member("viewer");

        // THEN
        assertProblem(send("DELETE", "/api/v1/sites/" + site + "/environments/production", owner, null), 409,
                "conflict");
        assertProblem(send("DELETE", "/api/v1/sites/" + site + "/environments/qa", owner, null), 404, "not_found");
        assertProblem(send("DELETE", "/api/v1/sites/" + site + "/environments/staging", viewer, null), 403,
                "forbidden");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM deletion_requests WHERE site_id = ?::uuid",
                Integer.class, site)).as("requests recorded").isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM environments WHERE site_id = ?::uuid", Integer.class,
                site)).as("environments").isEqualTo(2);
    }

    private HttpResponse<String> addEnvironment(final String name) throws IOException, InterruptedException {
        return send("POST", "/api/v1/sites/" + site + "/environments", owner, JSON.writeValueAsString(
                Map.of("name", name)));
    }

    private HttpResponse<String> create(final String token, final Map<String, ?> body)
            throws IOException, InterruptedException {
        return create(token, body, site);
    }

    private HttpResponse<String> create(final String token, final Map<String, ?> body, final String siteId)
            throws IOException, InterruptedException {
        return send("POST", "/api/v1/sites/" + siteId + "/deletion-requests", token, JSON.writeValueAsString(body));
    }

    private static String signedUp(final String name) {
        final String subject = "user-" + UUID.randomUUID();
        IDP.userinfo(subject, Map.of("sub", subject, "email", subject + "@example.com", "email_verified", true,
                "name", name));
        return IDP.token(subject);
    }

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
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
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

    private static void assertProblem(final HttpResponse<String> response, final int status, final String code) {
        assertThat(response.statusCode()).as("status code of %s", response.body()).isEqualTo(status);
        assertThat(json(response).get("code").asString()).as("reason code").isEqualTo(code);
        if ("validation_failed".equals(code)) {
            ValidationFailedAssertions.assertValidationFailed(response.body());
        }
    }

    /** A {@code 422 validation_failed} with an error at the pointer, with the code if one is given. */
    private static void assertFieldError(final HttpResponse<String> response, final String pointer,
            final @Nullable String code) {
        assertProblem(response, 422, "validation_failed");
        final List<JsonNode> errors = new ArrayList<>();
        json(response).get("errors").forEach(errors::add);
        assertThat(errors).as("errors of %s", response.body()).anySatisfy(error -> {
            assertThat(error.get("pointer").asString()).isEqualTo(pointer);
            if (code != null) {
                assertThat(error.get("code").asString()).isEqualTo(code);
            }
        });
    }
}
