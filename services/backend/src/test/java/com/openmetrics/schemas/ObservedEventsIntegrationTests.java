package com.openmetrics.schemas;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.identity.TestIdentityProvider;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Timestamp;
import java.time.Instant;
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
 * The Observed events API end to end: the event names a site sent and the properties seen with each, across its
 * environments or of one, read from the catalogue ingest records. That other organizations cannot reach them is checked
 * by {@code TenantIsolationIntegrationTests}.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class ObservedEventsIntegrationTests extends AbstractIntegrationTest {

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
        observeEvents();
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


    private static final Instant DAY1 = Instant.parse("2026-12-20T08:00:00Z");

    private static final Instant DAY2 = Instant.parse("2026-12-22T09:30:00Z");

    private static final Instant DAY3 = Instant.parse("2026-12-24T18:45:00Z");

    private UUID environment(final String name) {
        return jdbc.queryForObject("SELECT id FROM environments WHERE site_id = ?::uuid AND name = ?", UUID.class,
                site, name);
    }

    private void observedName(final String environment, final String eventName, final Instant first,
            final Instant last) {
        jdbc.update("""
                INSERT INTO observed_event_names (environment_id, event_name, first_seen_at, last_seen_at)
                VALUES (?, ?, ?, ?)
                """, environment(environment), eventName, Timestamp.from(first), Timestamp.from(last));
    }

    private void observedProperty(final String environment, final String eventName, final String path,
            final String type, final Instant first, final Instant last) {
        jdbc.update("""
                INSERT INTO observed_properties (environment_id, event_name, path, type, first_seen_at, last_seen_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """, environment(environment), eventName, path, type, Timestamp.from(first), Timestamp.from(last));
    }

    /** Production and staging sent signup with overlapping properties; production also sent pageviews. */
    private void observeEvents() {
        jdbc.update("INSERT INTO environments (site_id, name) VALUES (?::uuid, 'staging')", site);
        observedName("production", "signup", DAY2, DAY3);
        observedName("staging", "signup", DAY1, DAY2);
        observedName("production", "pageview", DAY1, DAY3);
        observedName("production", "Zebra", DAY1, DAY1);
        observedProperty("production", "signup", "plan", "string", DAY2, DAY3);
        observedProperty("staging", "signup", "plan", "string", DAY1, DAY2);
        observedProperty("staging", "signup", "plan", "null", DAY1, DAY1);
        observedProperty("production", "signup", "seats", "decimal", DAY2, DAY2);
        observedProperty("production", "signup", "seats", "integer", DAY2, DAY3);
        observedProperty("staging", "signup", "cart.items", "string[]", DAY1, DAY1);
        observedProperty("production", "pageview", "plan", "boolean", DAY1, DAY1);
    }

    @Test
    void shouldListTheEventNamesOfEveryEnvironmentByNameInByteOrder() throws IOException, InterruptedException {
        // WHEN
        final HttpResponse<String> response = send("GET", "/api/v1/sites/" + site + "/observed-events", owner, null);

        // THEN
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        final JsonNode data = json(response).get("data");
        assertThat(data).hasSize(3);
        assertThat(data.get(0).get("event_name").asString()).as("byte order: upper case first").isEqualTo("Zebra");
        assertThat(data.get(1).get("event_name").asString()).isEqualTo("pageview");
        final JsonNode signup = data.get(2);
        assertThat(signup.get("event_name").asString()).isEqualTo("signup");
        assertThat(Instant.parse(signup.get("first_seen_at").asString())).as("earliest of both").isEqualTo(DAY1);
        assertThat(Instant.parse(signup.get("last_seen_at").asString())).as("latest of both").isEqualTo(DAY3);
        assertThat(signup.get("property_count").asInt()).as("plan, seats, cart.items of signup only").isEqualTo(3);
        assertThat(data.get(1).get("property_count").asInt()).isEqualTo(1);
    }

    @Test
    void shouldListOneEnvironmentsEventNames() throws IOException, InterruptedException {
        // WHEN
        final JsonNode data = json(send("GET", "/api/v1/sites/" + site + "/observed-events?environment=staging",
                owner, null)).get("data");

        // THEN
        assertThat(data).hasSize(1);
        assertThat(data.get(0).get("event_name").asString()).isEqualTo("signup");
        assertThat(Instant.parse(data.get(0).get("last_seen_at").asString())).isEqualTo(DAY2);
        assertThat(data.get(0).get("property_count").asInt()).as("plan and cart.items").isEqualTo(2);
    }

    @Test
    void shouldGetThePropertiesOfAnEventWithTheirTypes() throws IOException, InterruptedException {
        // WHEN
        final HttpResponse<String> response = send("GET", "/api/v1/sites/" + site + "/observed-events/signup", owner,
                null);

        // THEN
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        final JsonNode event = json(response);
        assertThat(event.get("event_name").asString()).isEqualTo("signup");
        assertThat(Instant.parse(event.get("first_seen_at").asString())).isEqualTo(DAY1);
        assertThat(Instant.parse(event.get("last_seen_at").asString())).isEqualTo(DAY3);
        final JsonNode properties = event.get("properties");
        assertThat(properties).hasSize(3);
        assertThat(properties.get(0).get("path").asString()).isEqualTo("cart.items");
        assertThat(properties.get(0).get("types").toString()).isEqualTo("[\"string[]\"]");
        assertThat(properties.get(1).get("path").asString()).isEqualTo("plan");
        assertThat(properties.get(1).get("types").toString()).as("both environments, null last")
                .isEqualTo("[\"string\",\"null\"]");
        assertThat(Instant.parse(properties.get(1).get("first_seen_at").asString())).isEqualTo(DAY1);
        assertThat(Instant.parse(properties.get(1).get("last_seen_at").asString())).isEqualTo(DAY3);
        assertThat(properties.get(2).get("types").toString()).as("in the contract's order")
                .isEqualTo("[\"integer\",\"decimal\"]");
    }

    @Test
    void shouldGetTheEventOfOneEnvironment() throws IOException, InterruptedException {
        // WHEN
        final JsonNode event = json(send("GET", "/api/v1/sites/" + site + "/observed-events/signup?environment=production",
                owner, null));

        // THEN
        assertThat(Instant.parse(event.get("first_seen_at").asString())).isEqualTo(DAY2);
        assertThat(event.get("properties")).hasSize(2);
        assertThat(event.get("properties").get(0).get("types").toString()).isEqualTo("[\"string\"]");
    }

    @Test
    void shouldLetEveryMemberReadAndRefuseUnknownNamesAndEnvironments() throws IOException, InterruptedException {
        // GIVEN
        final String viewer = member("viewer");

        // WHEN / THEN
        assertThat(send("GET", "/api/v1/sites/" + site + "/observed-events/signup", viewer, null).statusCode())
                .isEqualTo(200);
        assertThat(send("GET", "/api/v1/sites/" + site + "/observed-events/never", owner, null).statusCode())
                .as("never sent").isEqualTo(404);
        assertThat(send("GET", "/api/v1/sites/" + site + "/observed-events/pageview?environment=staging", owner, null)
                .statusCode()).as("sent, but not in staging").isEqualTo(404);
        assertThat(send("GET", "/api/v1/sites/" + site + "/observed-events?environment=development", owner, null)
                .statusCode()).as("no such environment").isEqualTo(404);
        assertThat(send("GET", "/api/v1/sites/" + site + "/observed-events?environment=Not%20valid", owner, null)
                .statusCode()).as("invalid environment").isEqualTo(422);
        assertThat(send("GET", "/api/v1/sites/" + site + "/observed-events/bad%20name", owner, null).statusCode())
                .as("invalid name").isEqualTo(422);
        assertThat(send("GET", "/api/v1/sites/" + site + "/observed-events", null, null).statusCode())
                .isEqualTo(401);
    }

    @Test
    void shouldListNothingForASiteThatSentNothing() throws IOException, InterruptedException {
        // GIVEN
        final String empty = json(send("POST", "/api/v1/organizations/" + organization + "/sites", owner,
                JSON.writeValueAsString(Map.of("name", "Blog", "timezone", "UTC", "hostnames", List.of("blog.example.com")))))
                .get("id").asString();

        // WHEN / THEN
        assertThat(json(send("GET", "/api/v1/sites/" + empty + "/observed-events", owner, null)).get("data")).isEmpty();
    }
}
