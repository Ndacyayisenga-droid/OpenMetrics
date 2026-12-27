package com.openmetrics.stats;

import static com.openmetrics.ValidationFailedAssertions.assertValidationFailed;
import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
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
import java.util.stream.IntStream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
 * Saved segments end to end (contracts/openapi.yaml, Segments tag): saving, listing and deleting them through the
 * API with the roles of the organization. That other organizations cannot reach them is checked by
 * {@code TenantIsolationIntegrationTests}.
 *
 * <p>Requests commit in the server's threads, so the users of the test provider and everything they created are
 * deleted after each test.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class SegmentsIntegrationTests extends AbstractIntegrationTest {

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

    /** The owner of {@link #organization}. */
    private String owner;

    private UUID organization;

    /** A site of {@link #organization}. */
    private String site;

    @BeforeEach
    void signUpOwnerWithASite() throws IOException, InterruptedException {
        owner = signedUp("Ada Lovelace");
        organization = UUID.fromString(json(send("GET", "/api/v1/organizations", owner, null))
                .get("data").get(0).get("id").asString());
        site = createSite("segments-" + UUID.randomUUID().toString().substring(0, 8) + ".example.com");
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

    @Nested
    class Saving {

        @Test
        void shouldSaveASegmentAndListItSortedByName() throws IOException, InterruptedException {
            // GIVEN
            save(owner, "search traffic", List.of("channel:is:organic_search"));

            // WHEN
            final HttpResponse<String> saved = save(owner, "  German docs readers ",
                    List.of("country:is:DE", "page:contains:/docs"));

            // THEN
            assertThat(saved.statusCode()).as("status code (%s)", saved.body()).isEqualTo(201);
            final JsonNode segment = json(saved);
            assertThat(segment.get("name").asString()).as("name, trimmed").isEqualTo("German docs readers");
            assertThat(texts(segment.get("filters"))).as("filters")
                    .containsExactly("country:is:DE", "page:contains:/docs");
            assertThat(segment.get("deletable").asBoolean()).as("deletable by its creator").isTrue();
            assertThat(segment.get("created_at").asString()).as("created at").isNotBlank();
            final JsonNode list = json(send("GET", segments(), owner, null)).get("data");
            assertThat(names(list)).as("segments, sorted by name regardless of case")
                    .containsExactly("German docs readers", "search traffic");
            assertThat(list.get(0).get("id").asString()).as("id of the listed segment")
                    .isEqualTo(segment.get("id").asString());
        }

        @Test
        void shouldRecordTheSaveAndTheDeletionInTheAuditLog() throws IOException, InterruptedException {
            // GIVEN
            final String id = json(save(owner, "Germany", List.of("country:is:DE"))).get("id").asString();

            // WHEN
            final HttpResponse<String> deleted = send("DELETE", segments() + "/" + id, owner, null);

            // THEN
            assertThat(deleted.statusCode()).as("status code of the deletion").isEqualTo(204);
            assertThat(jdbc.queryForList("""
                    SELECT action || ' ' || (details ->> 'segment_id') FROM audit_log
                    WHERE organization_id = ? AND target_id = ? ORDER BY occurred_at, id
                    """, String.class, organization, UUID.fromString(site)))
                    .as("audit records of the site")
                    .contains("segment.created " + id, "segment.deleted " + id);
        }

        @Test
        void shouldRefuseANameTheSiteAlreadyHasInAnotherCase() throws IOException, InterruptedException {
            // GIVEN
            save(owner, "Germany", List.of("country:is:DE"));

            // WHEN
            final HttpResponse<String> response = save(owner, "GERMANY", List.of("country:is:AT"));

            // THEN
            assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(409);
            assertThat(json(response).get("code").asString()).as("code").isEqualTo("conflict");
        }

        @Test
        void shouldAllowTheSameNameOnAnotherSite() throws IOException, InterruptedException {
            // GIVEN
            save(owner, "Germany", List.of("country:is:DE"));
            final String other = createSite("other-" + UUID.randomUUID().toString().substring(0, 8) + ".example.com");

            // WHEN
            final HttpResponse<String> response = send("POST", "/api/v1/sites/" + other + "/segments", owner,
                    body("Germany", List.of("country:is:DE")));

            // THEN
            assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(201);
            assertThat(names(json(send("GET", "/api/v1/sites/" + other + "/segments", owner, null)).get("data")))
                    .as("segments of the other site").containsExactly("Germany");
        }

        @Test
        void shouldRefuseMoreThanFiftySegments() throws IOException, InterruptedException {
            // GIVEN
            for (final int index : IntStream.range(0, Segments.MAX_SEGMENTS).toArray()) {
                assertThat(save(owner, "Segment " + index, List.of("country:is:DE")).statusCode())
                        .as("status code of segment %d", index).isEqualTo(201);
            }

            // WHEN
            final HttpResponse<String> response = save(owner, "One too many", List.of("country:is:DE"));

            // THEN
            assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(409);
            assertThat(json(send("GET", segments(), owner, null)).get("data").size()).as("segments")
                    .isEqualTo(Segments.MAX_SEGMENTS);
        }

        @ParameterizedTest(name = "{0}")
        @CsvSource(delimiter = '|', value = {
            "an unknown dimension      | Germany | country:is:DE,postcode:is:1 | /filters/1",
            "an unknown operator       | Germany | country:like:DE              | /filters/0",
            "no value                  | Germany | country:is:                  | /filters/0",
            "only spaces as the name   | '   '   | country:is:DE                | /name",
            "six filters               | Germany | country:is:DE,country:is:AT,country:is:CH,country:is:FR,country:is:IT,country:is:ES | /filters",
        })
        void shouldRefuseAnInvalidSegment(final String label, final String name, final String filters,
                final String pointer) throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> response = save(owner, name, List.of(filters.split(",")));

            // THEN
            assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(422);
            assertThat(pointers(assertValidationFailed(response.body()))).as("pointers")
                    .contains(pointer);
            assertThat(json(send("GET", segments(), owner, null)).get("data").size()).as("segments").isZero();
        }

        @Test
        void shouldRefuseAMemberTheBodyDoesNotHave() throws IOException, InterruptedException {
            // GIVEN a typing mistake the contract rejects instead of ignoring (contracts/openapi.yaml, "Request bodies")
            final String body = JSON.writeValueAsString(Map.of("name", "Germany", "filters", List.of("country:is:DE"),
                    "shared", true));

            // WHEN
            final HttpResponse<String> response = send("POST", segments(), owner, body);

            // THEN
            assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(422);
            final JsonNode errors = assertValidationFailed(response.body());
            assertThat(errors.size()).as("errors").isEqualTo(1);
            assertThat(errors.get(0).get("pointer").asString()).as("pointer").isEqualTo("/shared");
            assertThat(errors.get(0).get("code").asString()).as("code").isEqualTo("unknown_member");
            assertThat(response.body()).as("the value is not repeated").doesNotContain("true");
            assertThat(json(send("GET", segments(), owner, null)).get("data").size()).as("segments").isZero();
        }

        @Test
        void shouldRefuseASegmentWithoutFilters() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> response = save(owner, "Nothing", List.of());

            // THEN
            assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(422);
            assertThat(json(send("GET", segments(), owner, null)).get("data").size()).as("segments").isZero();
        }
    }

    @Nested
    class Roles {

        @Test
        void shouldLetAViewerSaveSegmentsAndDeleteOnlyTheirOwn() throws IOException, InterruptedException {
            // GIVEN
            final String ownersSegment = json(save(owner, "Owner's", List.of("country:is:DE"))).get("id").asString();
            final String viewer = member("viewer");

            // WHEN
            final HttpResponse<String> saved = save(viewer, "Viewer's", List.of("country:is:AT"));
            final JsonNode list = json(send("GET", segments(), viewer, null)).get("data");
            final HttpResponse<String> deleteOthers = send("DELETE", segments() + "/" + ownersSegment, viewer, null);
            final HttpResponse<String> deleteOwn = send("DELETE", segments() + "/" + json(saved).get("id").asString(),
                    viewer, null);

            // THEN
            assertThat(saved.statusCode()).as("status code of the viewer's save (%s)", saved.body()).isEqualTo(201);
            assertThat(deletable(list)).as("what the viewer may delete")
                    .containsExactly("Owner's false", "Viewer's true");
            assertThat(deleteOthers.statusCode()).as("status code of deleting the owner's segment").isEqualTo(403);
            assertThat(json(deleteOthers).get("code").asString()).as("code").isEqualTo("forbidden");
            assertThat(deleteOwn.statusCode()).as("status code of deleting their own segment").isEqualTo(204);
            assertThat(names(json(send("GET", segments(), owner, null)).get("data"))).as("segments left")
                    .containsExactly("Owner's");
        }

        @Test
        void shouldLetAnAdminDeleteAnySegment() throws IOException, InterruptedException {
            // GIVEN
            final String viewer = member("viewer");
            final String viewersSegment = json(save(viewer, "Viewer's", List.of("country:is:AT"))).get("id").asString();
            final String admin = member("admin");

            // WHEN
            final JsonNode list = json(send("GET", segments(), admin, null)).get("data");
            final HttpResponse<String> deleted = send("DELETE", segments() + "/" + viewersSegment, admin, null);

            // THEN
            assertThat(deletable(list)).as("what the admin may delete").containsExactly("Viewer's true");
            assertThat(deleted.statusCode()).as("status code").isEqualTo(204);
            assertThat(json(send("GET", segments(), owner, null)).get("data").size()).as("segments left").isZero();
        }

        @Test
        void shouldAnswerNotFoundForASegmentOfAnotherSiteOrNoSegment() throws IOException, InterruptedException {
            // GIVEN
            final String other = createSite("other-" + UUID.randomUUID().toString().substring(0, 8) + ".example.com");
            final String othersSegment = json(send("POST", "/api/v1/sites/" + other + "/segments", owner,
                    body("Germany", List.of("country:is:DE")))).get("id").asString();

            // WHEN
            final HttpResponse<String> wrongSite = send("DELETE", segments() + "/" + othersSegment, owner, null);
            final HttpResponse<String> unknown = send("DELETE", segments() + "/" + UUID.randomUUID(), owner, null);

            // THEN
            assertThat(wrongSite.statusCode()).as("status code through another site").isEqualTo(404);
            assertThat(unknown.statusCode()).as("status code of an unknown segment").isEqualTo(404);
            assertThat(json(unknown).get("code").asString()).as("code").isEqualTo("not_found");
            assertThat(names(json(send("GET", "/api/v1/sites/" + other + "/segments", owner, null)).get("data")))
                    .as("segments of the other site").containsExactly("Germany");
        }
    }

    private String createSite(final String hostname) throws IOException, InterruptedException {
        final HttpResponse<String> created = send("POST", "/api/v1/organizations/" + organization + "/sites", owner,
                JSON.writeValueAsString(Map.of("name", "Example", "timezone", "Europe/Berlin",
                        "hostnames", List.of(hostname))));
        assertThat(created.statusCode()).as("status code of creating the site (%s)", created.body()).isEqualTo(201);
        return json(created).get("id").asString();
    }

    private String segments() {
        return "/api/v1/sites/" + site + "/segments";
    }

    private HttpResponse<String> save(final String token, final String name, final List<String> filters)
            throws IOException, InterruptedException {
        return send("POST", segments(), token, body(name, filters));
    }

    private static String body(final String name, final List<String> filters) {
        return JSON.writeValueAsString(Map.of("name", name, "filters", filters));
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
        jdbc.update("INSERT INTO memberships (organization_id, user_id, role) VALUES (?, ?, ?)", organization, user, role);
        return token;
    }

    private HttpResponse<String> send(final String method, final String path, final String token,
            final @Nullable String body) throws IOException, InterruptedException {
        final HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + token)
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body))
                .build();
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        }
    }

    private static JsonNode json(final HttpResponse<String> response) {
        return JSON.readTree(response.body());
    }

    private static List<String> texts(final JsonNode array) {
        final List<String> texts = new ArrayList<>();
        array.forEach(node -> texts.add(node.asString()));
        return texts;
    }

    private static List<String> pointers(final JsonNode errors) {
        final List<String> pointers = new ArrayList<>();
        errors.forEach(error -> pointers.add(error.get("pointer").asString()));
        return pointers;
    }

    private static List<String> names(final JsonNode segments) {
        final List<String> names = new ArrayList<>();
        segments.forEach(segment -> names.add(segment.get("name").asString()));
        return names;
    }

    private static List<String> deletable(final JsonNode segments) {
        final List<String> deletable = new ArrayList<>();
        segments.forEach(segment -> deletable.add(segment.get("name").asString() + " "
                + segment.get("deletable").asBoolean()));
        return deletable;
    }
}
