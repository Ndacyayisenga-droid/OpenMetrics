package com.openmetrics.schemas;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.ValidationFailedAssertions;
import com.openmetrics.identity.TestIdentityProvider;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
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
 * The Event schemas API end to end: creating, versioning, reading, listing and deleting schemas, with the checks of a
 * definition and the roles. That other organizations cannot reach them is checked by
 * {@code TenantIsolationIntegrationTests}.
 *
 * <p>Requests commit in the server's threads, so the users of the test provider and everything they created are
 * deleted after each test.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class EventSchemasIntegrationTests extends AbstractIntegrationTest {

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
                JSON.writeValueAsString(Map.of("name", "Shop", "timezone", "Europe/Berlin",
                        "hostnames", List.of("shop.example.com"))));
        assertThat(created.statusCode()).as("status code of creating the site").isEqualTo(201);
        site = json(created).get("id").asString();
    }

    @AfterEach
    void deleteUsersAndTheirData() {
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
        jdbc.update("INSERT INTO memberships (organization_id, user_id, role) VALUES (?, ?, ?)", organization, user, role);
        return token;
    }

    private HttpResponse<String> send(final String method, final String path, final @Nullable String token,
            final @Nullable String body) throws IOException, InterruptedException {
        final HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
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

    private String schemas() {
        return "/api/v1/sites/" + site + "/event-schemas";
    }

    private HttpResponse<String> create(final String token, final Map<String, Object> body)
            throws IOException, InterruptedException {
        return send("POST", schemas(), token, JSON.writeValueAsString(body));
    }

    private HttpResponse<String> create(final String eventName, final List<Map<String, Object>> properties)
            throws IOException, InterruptedException {
        final HttpResponse<String> response = create(owner, Map.of("event_name", eventName, "properties", properties));
        assertThat(response.statusCode()).as("status code of creating %s (%s)", eventName, response.body())
                .isEqualTo(201);
        return response;
    }

    private HttpResponse<String> update(final String token, final String eventName, final Map<String, Object> body)
            throws IOException, InterruptedException {
        return send("PUT", schemas() + "/" + eventName, token, JSON.writeValueAsString(body));
    }

    private static void assertProblem(final HttpResponse<String> response, final int status, final String code) {
        assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(status);
        assertThat(response.headers().firstValue("Content-Type")).as("content type").hasValue("application/problem+json");
        assertThat(json(response).get("code").asString()).as("reason code").isEqualTo(code);
        if ("validation_failed".equals(code)) {
            ValidationFailedAssertions.assertValidationFailed(response.body());
        }
    }

    /** Asserts a validation failure whose first field error has the pointer and code. */
    private static void assertFieldError(final HttpResponse<String> response, final String pointer,
            final String code) {
        assertProblem(response, 422, "validation_failed");
        final JsonNode error = json(response).get("errors").get(0);
        assertThat(List.of(error.get("pointer").asString(), error.get("code").asString())).as("field error")
                .containsExactly(pointer, code);
    }

    private static List<String> values(final JsonNode array, final String field) {
        final List<String> values = new ArrayList<>();
        array.forEach(item -> values.add(item.get(field).asString()));
        return values;
    }

    private static Map<String, Object> property(final String path, final String type) {
        return Map.of("path", path, "type", type);
    }

    @Nested
    class Create {

        @Test
        void shouldCreateVersionOneWithThePropertiesSortedByPath() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> response = create(owner, Map.of("event_name", "signup",
                    "description", "A visitor created an account.", "properties", List.of(
                            Map.of("path", "plan", "type", "string", "required", true,
                                    "allowed_values", List.of("free", "pro", "team"), "description", "The plan."),
                            property("cart.total", "decimal"),
                            Map.of("path", "seats", "type", "integer", "allowed_values", List.of()))));

            // THEN
            assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(201);
            final JsonNode schema = json(response);
            assertThat(schema.get("event_name").asString()).as("event name").isEqualTo("signup");
            assertThat(schema.get("version").asInt()).as("version").isEqualTo(1);
            assertThat(schema.get("description").asString()).as("description").isEqualTo("A visitor created an account.");
            assertThat(schema.get("created_at").isString()).as("created_at present").isTrue();
            final JsonNode properties = schema.get("properties");
            assertThat(values(properties, "path")).as("paths").containsExactly("cart.total", "plan", "seats");
            assertThat(properties.get(0).toString()).as("an optional property without allowed values")
                    .isEqualTo("{\"path\":\"cart.total\",\"type\":\"decimal\",\"required\":false,"
                            + "\"allowed_values\":null,\"description\":null}");
            assertThat(properties.get(1).toString()).as("a required property with allowed values")
                    .isEqualTo("{\"path\":\"plan\",\"type\":\"string\",\"required\":true,"
                            + "\"allowed_values\":[\"free\",\"pro\",\"team\"],\"description\":\"The plan.\"}");
            assertThat(properties.get(2).get("allowed_values").isNull()).as("empty allowed values").isTrue();
        }

        @Test
        void shouldStoreAllowedNumbersByTheirType() throws IOException, InterruptedException {
            // WHEN
            final JsonNode properties = json(create("order", List.of(
                    Map.of("path", "quantity", "type", "integer[]", "allowed_values", List.of(1, 2.0, -9007199254740991L)),
                    Map.of("path", "rate", "type", "decimal", "allowed_values", List.of(0.5, 2))))).get("properties");

            // THEN
            assertThat(properties.get(0).get("allowed_values").toString()).as("integers")
                    .isEqualTo("[1,2,-9007199254740991]");
            assertThat(properties.get(1).get("allowed_values").toString()).as("decimals").isEqualTo("[0.5,2]");
        }

        @Test
        void shouldAcceptAnEventWithoutProperties() throws IOException, InterruptedException {
            // WHEN
            final JsonNode schema = json(create("logout", List.of()));

            // THEN
            assertThat(schema.get("properties").size()).as("properties").isZero();
            assertThat(schema.get("description").isNull()).as("description is null").isTrue();
        }

        @Test
        void shouldRefuseAnEventThatHasASchema() throws IOException, InterruptedException {
            // GIVEN
            create("signup", List.of());

            // WHEN
            final HttpResponse<String> response = create(owner, Map.of("event_name", "signup", "properties", List.of()));

            // THEN
            assertProblem(response, 409, "conflict");
        }

        @Test
        void shouldRefuseTheFiveHundredAndFirstSchema() throws IOException, InterruptedException {
            // GIVEN 500 schemas
            for (int i = 0; i < EventSchemas.MAX_SCHEMAS; i++) {
                jdbc.update("INSERT INTO event_definitions (site_id, event_name, version) VALUES (?::uuid, ?, 1)", site,
                        "event_" + i);
            }

            // WHEN
            final HttpResponse<String> response = create(owner, Map.of("event_name", "one_more", "properties", List.of()));

            // THEN
            assertProblem(response, 409, "conflict");
        }

        @Test
        void shouldTellEveryInvalidFieldOfTheDefinition() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> response = create(owner, Map.of("event_name", "signup",
                    "description", "  ", "properties", List.of(
                            property("plan", "string"),
                            property("plan", "string"),
                            property("cart", "decimal"),
                            property("cart.total", "decimal"),
                            Map.of("path", "newsletter", "type", "boolean", "allowed_values", List.of(true)),
                            Map.of("path", "size", "type", "string[]", "allowed_values", List.of("s", 1, "s",
                                    "x".repeat(1025))),
                            Map.of("path", "seats", "type", "integer", "allowed_values", List.of(1.5, 9007199254740992L)),
                            Map.of("path", "rate", "type", "decimal", "allowed_values", List.of("high"),
                                    "description", " "))));

            // THEN
            assertProblem(response, 422, "validation_failed");
            final List<String> errors = new ArrayList<>();
            json(response).get("errors").forEach(error ->
                    errors.add(error.get("pointer").asString() + " " + error.get("code").asString()));
            assertThat(errors).as("field errors").containsExactlyInAnyOrder(
                    "/description invalid_format",
                    "/properties/1/path duplicate",
                    "/properties/2/path invalid_format",
                    "/properties/4/allowed_values out_of_range",
                    "/properties/5/allowed_values/1 invalid_type",
                    "/properties/5/allowed_values/2 duplicate",
                    "/properties/5/allowed_values/3 too_long",
                    "/properties/6/allowed_values/0 invalid_type",
                    "/properties/6/allowed_values/1 out_of_range",
                    "/properties/7/allowed_values/0 invalid_type",
                    "/properties/7/description invalid_format");
            assertThat(json(send("GET", schemas(), owner, null)).get("data").size()).as("schemas").isZero();
        }

        @Test
        void shouldCountNumericallyEqualValuesAsDuplicates() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> response = send("POST", schemas(), owner, """
                    {"event_name":"order","properties":[{"path":"rate","type":"decimal","allowed_values":[2,2.0,1.5]}]}
                    """);

            // THEN
            assertFieldError(response, "/properties/0/allowed_values/1", "duplicate");
        }

        @Test
        void shouldRejectWhatTheContractForbids() throws IOException, InterruptedException {
            assertFieldError(create(owner, Map.of("event_name", "sign up", "properties", List.of())),
                    "/event_name", "invalid_format");
            assertProblem(create(owner, Map.of("event_name", "signup", "properties",
                    List.of(property("cart.items.first.name", "string")))), 422, "validation_failed");
            assertProblem(create(owner, Map.of("event_name", "signup", "properties",
                    List.of(property("plan", "text")))), 422, "validation_failed");
            assertProblem(create(owner, Map.of("event_name", "signup", "properties",
                    IntStream.range(0, 51).mapToObj(i -> property("p" + i, "string")).toList())), 422,
                    "validation_failed");
        }

        @Test
        void shouldTakeLeftOutPropertiesAsNone() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> response = create(owner, Map.of("event_name", "logout"));

            // THEN
            assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(201);
            assertThat(json(response).get("properties").size()).as("properties").isZero();
        }

        @Test
        void shouldRecordTheSchemaInTheAuditLog() throws IOException, InterruptedException {
            // WHEN
            create("signup", List.of(property("plan", "string")));

            // THEN
            final Map<String, Object> entry = jdbc.queryForMap("""
                    SELECT target_type, target_id, details::text AS details FROM audit_log
                    WHERE organization_id = ? AND action = 'event_schema.created'
                    """, organization);
            assertThat(entry.get("target_id")).as("target ID").isEqualTo(UUID.fromString(site));
            final JsonNode details = JSON.readTree((String) entry.get("details"));
            assertThat(List.of(details.get("event_name").asString(), details.get("version").asString()))
                    .as("details").containsExactly("signup", "1");
        }

        @Test
        void shouldForbidAViewerAndLetAnAdminCreate() throws IOException, InterruptedException {
            assertProblem(create(member("viewer"), Map.of("event_name", "signup", "properties", List.of())), 403,
                    "forbidden");
            assertThat(create(member("admin"), Map.of("event_name", "signup", "properties", List.of())).statusCode())
                    .as("status code of an admin").isEqualTo(201);
        }

        @Test
        void shouldHideTheSiteFromStrangers() throws IOException, InterruptedException {
            assertProblem(create(signedUp("Mallory"), Map.of("event_name", "signup", "properties", List.of())), 404,
                    "not_found");
        }
    }

    @Nested
    class Versions {

        @Test
        void shouldAddAVersionAndKeepTheEarlierOnes() throws IOException, InterruptedException {
            // GIVEN
            create("signup", List.of(property("plan", "string")));

            // WHEN
            final HttpResponse<String> response = update(owner, "signup", Map.of("description", "Version two",
                    "properties", List.of(property("plan", "string"), property("seats", "integer"))));

            // THEN
            assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(200);
            assertThat(json(response).get("version").asInt()).as("new version").isEqualTo(2);
            final JsonNode latest = json(send("GET", schemas() + "/signup", owner, null));
            assertThat(latest.get("version").asInt()).as("latest version").isEqualTo(2);
            assertThat(values(latest.get("properties"), "path")).as("latest paths").containsExactly("plan", "seats");
            final JsonNode first = json(send("GET", schemas() + "/signup/versions/1", owner, null));
            assertThat(first.get("version").asInt()).as("version 1").isEqualTo(1);
            assertThat(first.get("description").isNull()).as("description of version 1").isTrue();
            assertThat(values(first.get("properties"), "path")).as("paths of version 1").containsExactly("plan");
            assertThat(values(json(send("GET", schemas() + "/signup/versions", owner, null)).get("data"), "version"))
                    .as("versions, newest first").containsExactly("2", "1");
        }

        @Test
        void shouldPageTheVersions() throws IOException, InterruptedException {
            // GIVEN three versions
            create("signup", List.of());
            update(owner, "signup", Map.of("properties", List.of()));
            update(owner, "signup", Map.of("properties", List.of()));

            // WHEN
            final JsonNode first = json(send("GET", schemas() + "/signup/versions?limit=2", owner, null));
            final JsonNode second = json(send("GET", schemas() + "/signup/versions?limit=2&cursor="
                    + first.get("next_cursor").asString(), owner, null));

            // THEN
            assertThat(values(first.get("data"), "version")).as("first page").containsExactly("3", "2");
            assertThat(values(second.get("data"), "version")).as("second page").containsExactly("1");
            assertThat(second.get("next_cursor").isNull()).as("no third page").isTrue();
        }

        @Test
        void shouldRefuseTheThousandAndFirstVersion() throws IOException, InterruptedException {
            // GIVEN a schema at its last version
            create("signup", List.of());
            jdbc.update("UPDATE event_definitions SET version = ? WHERE site_id = ?::uuid", EventSchemas.MAX_VERSIONS,
                    site);

            // WHEN
            final HttpResponse<String> response = update(owner, "signup", Map.of("properties", List.of()));

            // THEN
            assertProblem(response, 409, "conflict");
        }

        @Test
        void shouldCheckTheNewVersionLikeANewSchema() throws IOException, InterruptedException {
            // GIVEN
            create("signup", List.of());

            // WHEN
            final HttpResponse<String> response = update(owner, "signup", Map.of("properties",
                    List.of(property("plan", "string"), property("plan", "integer"))));

            // THEN
            assertFieldError(response, "/properties/1/path", "duplicate");
            assertThat(json(send("GET", schemas() + "/signup", owner, null)).get("version").asInt())
                    .as("latest version").isEqualTo(1);
        }

        @Test
        void shouldNotFindAnEventWithoutSchemaOrAMissingVersion() throws IOException, InterruptedException {
            // GIVEN
            create("signup", List.of());

            // THEN
            assertProblem(update(owner, "logout", Map.of("properties", List.of())), 404, "not_found");
            assertProblem(send("GET", schemas() + "/logout", owner, null), 404, "not_found");
            assertProblem(send("GET", schemas() + "/logout/versions", owner, null), 404, "not_found");
            assertProblem(send("GET", schemas() + "/signup/versions/2", owner, null), 404, "not_found");
        }

        @Test
        void shouldForbidAViewerToChangeButLetThemRead() throws IOException, InterruptedException {
            // GIVEN
            create("signup", List.of());
            final String viewer = member("viewer");

            // THEN
            assertProblem(update(viewer, "signup", Map.of("properties", List.of())), 403, "forbidden");
            assertThat(send("GET", schemas() + "/signup", viewer, null).statusCode()).as("viewer reads it")
                    .isEqualTo(200);
            assertThat(send("GET", schemas() + "/signup/versions", viewer, null).statusCode())
                    .as("viewer reads the versions").isEqualTo(200);
        }
    }

    @Nested
    class Listing {

        @Test
        void shouldListTheLatestVersionOfEachSchemaByEventName() throws IOException, InterruptedException {
            // GIVEN
            create("signup", List.of());
            update(owner, "signup", Map.of("properties", List.of(property("plan", "string"))));
            create("Checkout", List.of());
            create("app.open", List.of());

            // WHEN
            final JsonNode page = json(send("GET", schemas(), member("viewer"), null));

            // THEN: byte order, so capitals come first
            assertThat(values(page.get("data"), "event_name")).as("event names")
                    .containsExactly("Checkout", "app.open", "signup");
            assertThat(page.get("data").get(2).get("version").asInt()).as("latest version of signup").isEqualTo(2);
            assertThat(page.get("next_cursor").isNull()).as("no next page").isTrue();
        }

        @Test
        void shouldPageTheSchemas() throws IOException, InterruptedException {
            // GIVEN
            create("a", List.of());
            create("b", List.of());
            update(owner, "b", Map.of("properties", List.of()));
            create("c", List.of());

            // WHEN
            final JsonNode first = json(send("GET", schemas() + "?limit=2", owner, null));
            final JsonNode second = json(send("GET", schemas() + "?limit=2&cursor="
                    + first.get("next_cursor").asString(), owner, null));

            // THEN
            assertThat(values(first.get("data"), "event_name")).as("first page").containsExactly("a", "b");
            assertThat(values(second.get("data"), "event_name")).as("second page").containsExactly("c");
        }

        @Test
        void shouldAnswerAnEmptyPageAfterTheLastSchemaWasDeleted() throws IOException, InterruptedException {
            // GIVEN
            create("a", List.of());
            create("b", List.of());
            create("c", List.of());
            final String cursor = json(send("GET", schemas() + "?limit=2", owner, null)).get("next_cursor").asString();
            send("DELETE", schemas() + "/b", owner, null);

            // WHEN
            final JsonNode page = json(send("GET", schemas() + "?cursor=" + cursor, owner, null));

            // THEN
            assertThat(page.get("data").size()).as("schemas").isZero();
        }

        @Test
        void shouldRejectAnInvalidCursor() throws IOException, InterruptedException {
            assertFieldError(send("GET", schemas() + "?cursor=nonsense", owner, null), "#/query/cursor",
                    "invalid_format");
        }
    }

    @Nested
    class Delete {

        @Test
        void shouldDeleteEveryVersionAndLetTheSchemaStartAgain() throws IOException, InterruptedException {
            // GIVEN
            create("signup", List.of(property("plan", "string")));
            update(owner, "signup", Map.of("properties", List.of()));

            // WHEN
            final HttpResponse<String> response = send("DELETE", schemas() + "/signup", owner, null);

            // THEN
            assertThat(response.statusCode()).as("status code").isEqualTo(204);
            assertProblem(send("GET", schemas() + "/signup", owner, null), 404, "not_found");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM event_property_definitions", Integer.class))
                    .as("property rows left").isZero();
            assertThat(json(create("signup", List.of())).get("version").asInt()).as("version after recreating")
                    .isEqualTo(1);
            assertThat(jdbc.queryForObject("""
                    SELECT details->>'event_name' FROM audit_log
                    WHERE organization_id = ? AND action = 'event_schema.deleted'
                    """, String.class, organization)).as("audited event name").isEqualTo("signup");
        }

        @Test
        void shouldNotFindAnEventWithoutSchema() throws IOException, InterruptedException {
            assertProblem(send("DELETE", schemas() + "/signup", owner, null), 404, "not_found");
        }

        @Test
        void shouldForbidAViewerToDelete() throws IOException, InterruptedException {
            // GIVEN
            create("signup", List.of());

            // WHEN
            final HttpResponse<String> response = send("DELETE", schemas() + "/signup", member("viewer"), null);

            // THEN
            assertProblem(response, 403, "forbidden");
            assertThat(send("GET", schemas() + "/signup", owner, null).statusCode()).as("schema kept").isEqualTo(200);
        }

        @Test
        void shouldDeleteTheSchemasWithTheirSite() throws IOException, InterruptedException {
            // GIVEN
            create("signup", List.of(property("plan", "string")));

            // WHEN the site is deleted for good
            jdbc.update("DELETE FROM sites WHERE id = ?::uuid", site);

            // THEN
            assertThat(jdbc.queryForObject("SELECT count(*) FROM event_definitions WHERE site_id = ?::uuid",
                    Integer.class, site)).as("schemas left").isZero();
        }
    }

    /** The read endpoints with a secret API key with the {@code schemas:read} scope (the openmetrics CLI, #126). */
    @Nested
    class WithAnApiKey {

        private static final SecureRandom RANDOM = new SecureRandom();

        private String apiKey(final UUID organizationId, final String... scopes) {
            final StringBuilder secret = new StringBuilder("om_sk_");
            final String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
            for (int i = 0; i < 40; i++) {
                secret.append(alphabet.charAt(RANDOM.nextInt(alphabet.length())));
            }
            final String value = secret.toString();
            try {
                jdbc.update("INSERT INTO api_keys (organization_id, name, scopes, prefix, key_hash) VALUES (?, ?, ?, ?, ?)",
                        organizationId, "CLI", scopes, value.substring(0, 14),
                        MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.US_ASCII)));
            } catch (final NoSuchAlgorithmException exception) {
                throw new IllegalStateException(exception);
            }
            return value;
        }

        @Test
        void shouldReadTheSchemasLikeAMemberOfTheOrganization() throws IOException, InterruptedException {
            // GIVEN
            create("checkout", List.of(property("plan", "string")));
            assertThat(update(owner, "checkout", Map.of("properties", List.of(property("plan", "string"),
                    property("seats", "integer")))).statusCode()).as("second version").isEqualTo(200);
            final String secret = apiKey(organization, "schemas:read");

            // WHEN / THEN
            for (final String path : List.of(schemas(), schemas() + "/checkout", schemas() + "/checkout/versions",
                    schemas() + "/checkout/versions/1")) {
                final HttpResponse<String> withKey = send("GET", path, secret, null);
                assertThat(withKey.statusCode()).as("%s (%s)", path, withKey.body()).isEqualTo(200);
                assertThat(json(withKey)).as("%s as for a member", path).isEqualTo(json(send("GET", path, owner, null)));
                assertThat(withKey.headers().firstValue("RateLimit-Limit")).as("%s RateLimit-Limit", path).isPresent();
            }
            assertThat(json(send("GET", schemas() + "/checkout", secret, null)).get("version").asInt())
                    .as("the latest version").isEqualTo(2);
        }

        @Test
        void shouldNotFindTheSchemasOfAnotherOrganizationOrAMissingOne() throws IOException, InterruptedException {
            // GIVEN
            create("checkout", List.of(property("plan", "string")));
            final String stranger = signedUp("Mallory");
            final UUID other = UUID.fromString(json(send("GET", "/api/v1/organizations", stranger, null))
                    .get("data").get(0).get("id").asString());
            final String secret = apiKey(other, "schemas:read");

            // WHEN / THEN
            assertProblem(send("GET", schemas(), secret, null), 404, "not_found");
            assertProblem(send("GET", schemas() + "/checkout", secret, null), 404, "not_found");
            assertProblem(send("GET", schemas() + "/missing", apiKey(organization, "schemas:read"), null), 404,
                    "not_found");
        }

        @Test
        void shouldRefuseAKeyWithoutSchemasRead() throws IOException, InterruptedException {
            // GIVEN
            final String secret = apiKey(organization, "stats:read", "events:write");

            // WHEN
            final HttpResponse<String> response = send("GET", schemas(), secret, null);

            // THEN
            assertProblem(response, 403, "insufficient_scope");
            assertThat(json(response).get("detail").asString()).as("detail").contains("schemas:read");
        }

        @Test
        void shouldNotServeTheStatsToASchemasKey() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> response = send("GET", "/api/v1/sites/" + site + "/stats/realtime",
                    apiKey(organization, "schemas:read"), null);

            // THEN
            assertProblem(response, 403, "insufficient_scope");
        }

        @Test
        void shouldRefuseChangesWithAKey() throws IOException, InterruptedException {
            // GIVEN
            create("checkout", List.of(property("plan", "string")));
            final String secret = apiKey(organization, "schemas:read");

            // WHEN
            final HttpResponse<String> created = create(secret, Map.of("event_name", "signup", "properties", List.of()));
            final HttpResponse<String> updated = update(secret, "checkout", Map.of("properties", List.of()));
            final HttpResponse<String> deleted = send("DELETE", schemas() + "/checkout", secret, null);

            // THEN
            assertProblem(created, 401, "unauthenticated");
            assertProblem(updated, 401, "unauthenticated");
            assertProblem(deleted, 401, "unauthenticated");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM event_definitions WHERE site_id = ?::uuid",
                    Integer.class, site)).as("schemas").isEqualTo(1);
            assertThat(json(send("GET", schemas() + "/checkout", owner, null)).get("version").asInt())
                    .as("version").isEqualTo(1);
        }
    }
}
