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
 * Annotations end to end (contracts/openapi.yaml, Annotations tag): adding, listing, changing and deleting them
 * through the API with the roles of the organization. That other organizations cannot reach them is checked by
 * {@code TenantIsolationIntegrationTests}.
 *
 * <p>Requests commit in the server's threads, so the users of the test provider and everything they created are
 * deleted after each test.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class AnnotationsIntegrationTests extends AbstractIntegrationTest {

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
        site = createSite("annotations-" + UUID.randomUUID().toString().substring(0, 8) + ".example.com");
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
    class Adding {

        @Test
        void shouldAddAnnotationsAndListThemByDate() throws IOException, InterruptedException {
            // GIVEN
            add(owner, "2026-12-11", "Newsletter campaign");

            // WHEN
            final HttpResponse<String> added = add(owner, "2026-12-09", "  Released the new pricing page ");

            // THEN
            assertThat(added.statusCode()).as("status code (%s)", added.body()).isEqualTo(201);
            final JsonNode annotation = json(added);
            assertThat(annotation.get("date").asString()).as("date").isEqualTo("2026-12-09");
            assertThat(annotation.get("text").asString()).as("text, trimmed").isEqualTo("Released the new pricing page");
            assertThat(annotation.get("editable").asBoolean()).as("editable by its creator").isTrue();
            assertThat(annotation.get("created_at").asString()).as("created at").isNotBlank();
            final JsonNode list = json(send("GET", annotations(), owner, null)).get("data");
            assertThat(listed(list)).as("annotations, sorted by date")
                    .containsExactly("2026-12-09 Released the new pricing page true", "2026-12-11 Newsletter campaign true");
            assertThat(list.get(0).get("id").asString()).as("id of the listed annotation")
                    .isEqualTo(annotation.get("id").asString());
        }

        @Test
        void shouldKeepTheDayWhenTheSiteTimezoneChanges() throws IOException, InterruptedException {
            // GIVEN
            add(owner, "2026-12-09", "Release");

            // WHEN
            final HttpResponse<String> changed = send("PATCH", "/api/v1/sites/" + site, owner,
                    JSON.writeValueAsString(Map.of("timezone", "Pacific/Auckland")));

            // THEN
            assertThat(changed.statusCode()).as("status code of the timezone change (%s)", changed.body())
                    .isEqualTo(200);
            assertThat(listed(json(send("GET", annotations(), owner, null)).get("data"))).as("annotations")
                    .containsExactly("2026-12-09 Release true");
        }

        @Test
        void shouldRecordAdditionsChangesAndDeletionsInTheAuditLog() throws IOException, InterruptedException {
            // GIVEN
            final String id = json(add(owner, "2026-12-09", "Release")).get("id").asString();
            send("PATCH", annotations() + "/" + id, owner, JSON.writeValueAsString(Map.of("text", "Release 2")));

            // WHEN
            final HttpResponse<String> deleted = send("DELETE", annotations() + "/" + id, owner, null);

            // THEN
            assertThat(deleted.statusCode()).as("status code of the deletion").isEqualTo(204);
            assertThat(jdbc.queryForList("""
                    SELECT action || ' ' || (details ->> 'annotation_id') FROM audit_log
                    WHERE organization_id = ? AND target_id = ? AND action LIKE 'annotation.%' ORDER BY occurred_at, id
                    """, String.class, organization, UUID.fromString(site)))
                    .as("audit records of the site")
                    .containsExactly("annotation.created " + id, "annotation.changed " + id, "annotation.deleted " + id);
        }

        @Test
        void shouldRefuseMoreThanTheMostAnnotations() throws IOException, InterruptedException {
            // GIVEN: the most annotations a site may have, written directly to save time
            jdbc.update("INSERT INTO annotations (site_id, date, text) SELECT ?, DATE '2026-01-01' + n, 'Note ' || n"
                    + " FROM generate_series(1, ?) AS n", UUID.fromString(site), Annotations.MAX_ANNOTATIONS);

            // WHEN
            final HttpResponse<String> response = add(owner, "2026-12-09", "One too many");

            // THEN
            assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(409);
            assertThat(json(response).get("code").asString()).as("code").isEqualTo("conflict");
            assertThat(json(send("GET", annotations(), owner, null)).get("data").size()).as("annotations")
                    .isEqualTo(Annotations.MAX_ANNOTATIONS);
        }

        @ParameterizedTest(name = "{0}")
        @CsvSource(delimiter = '|', value = {
            "only spaces as the text | 2026-12-09 | '   '      | /text",
            "a text that is too long | 2026-12-09 | LONG       | /text",
            "a day before 2000       | 1999-12-31 | Release    | /date",
            "a day after 2099        | 2100-01-01 | Release    | /date",
        })
        void shouldRefuseAnInvalidAnnotation(final String label, final String date, final String text,
                final String pointer) throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> response = add(owner, date, "LONG".equals(text) ? "x".repeat(121) : text);

            // THEN
            assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(422);
            assertThat(pointers(assertValidationFailed(response.body()))).as("pointers").contains(pointer);
            assertThat(json(send("GET", annotations(), owner, null)).get("data").size()).as("annotations").isZero();
        }

        @Test
        void shouldAcceptTheFirstAndLastDayAndTheLongestText() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> first = add(owner, "2000-01-01", "x".repeat(Annotations.MAX_TEXT_LENGTH));
            final HttpResponse<String> last = add(owner, "2099-12-31", "Last");

            // THEN
            assertThat(first.statusCode()).as("status code of the first day (%s)", first.body()).isEqualTo(201);
            assertThat(last.statusCode()).as("status code of the last day (%s)", last.body()).isEqualTo(201);
        }

        @Test
        void shouldRefuseADateThatIsNoDate() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> response = add(owner, "2026-02-30", "Release");

            // THEN
            assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(400);
            assertThat(json(send("GET", annotations(), owner, null)).get("data").size()).as("annotations").isZero();
        }
    }

    @Nested
    class Changing {

        @Test
        void shouldChangeTheDateOrTheTextAndKeepTheOther() throws IOException, InterruptedException {
            // GIVEN
            final String id = json(add(owner, "2026-12-09", "Release")).get("id").asString();

            // WHEN
            final HttpResponse<String> date = send("PATCH", annotations() + "/" + id, owner,
                    JSON.writeValueAsString(Map.of("date", "2026-12-10")));
            final HttpResponse<String> text = send("PATCH", annotations() + "/" + id, owner,
                    JSON.writeValueAsString(Map.of("text", " Release 2 ")));

            // THEN
            assertThat(date.statusCode()).as("status code of the date change (%s)", date.body()).isEqualTo(200);
            assertThat(listed(List.of(json(date)))).as("after the date change")
                    .containsExactly("2026-12-10 Release true");
            assertThat(listed(List.of(json(text)))).as("after the text change")
                    .containsExactly("2026-12-10 Release 2 true");
            assertThat(listed(json(send("GET", annotations(), owner, null)).get("data"))).as("stored")
                    .containsExactly("2026-12-10 Release 2 true");
        }

        @ParameterizedTest(name = "{0}")
        @CsvSource(delimiter = '|', value = {
            "nothing                 | {}                    | ''",
            "only spaces as the text | {\"text\": \"  \"}     | /text",
            "a day after 2099        | {\"date\": \"2100-01-01\"} | /date",
        })
        void shouldRefuseAnInvalidChange(final String label, final String body, final String pointer)
                throws IOException, InterruptedException {
            // GIVEN
            final String id = json(add(owner, "2026-12-09", "Release")).get("id").asString();

            // WHEN
            final HttpResponse<String> response = send("PATCH", annotations() + "/" + id, owner, body);

            // THEN
            assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(422);
            assertThat(pointers(assertValidationFailed(response.body()))).as("pointers").contains(pointer);
            assertThat(listed(json(send("GET", annotations(), owner, null)).get("data"))).as("unchanged")
                    .containsExactly("2026-12-09 Release true");
        }
    }

    @Nested
    class Roles {

        @Test
        void shouldLetAViewerAddAnnotationsAndChangeOrDeleteOnlyTheirOwn() throws IOException, InterruptedException {
            // GIVEN
            final String ownersAnnotation = json(add(owner, "2026-12-09", "Owner's")).get("id").asString();
            final String viewer = member("viewer");

            // WHEN
            final HttpResponse<String> added = add(viewer, "2026-12-10", "Viewer's");
            final String viewersAnnotation = json(added).get("id").asString();
            final JsonNode list = json(send("GET", annotations(), viewer, null)).get("data");
            final HttpResponse<String> changeOthers = send("PATCH", annotations() + "/" + ownersAnnotation, viewer,
                    JSON.writeValueAsString(Map.of("text", "Changed")));
            final HttpResponse<String> deleteOthers = send("DELETE", annotations() + "/" + ownersAnnotation, viewer,
                    null);
            final HttpResponse<String> changeOwn = send("PATCH", annotations() + "/" + viewersAnnotation, viewer,
                    JSON.writeValueAsString(Map.of("text", "Viewer's, changed")));
            final HttpResponse<String> deleteOwn = send("DELETE", annotations() + "/" + viewersAnnotation, viewer,
                    null);

            // THEN
            assertThat(added.statusCode()).as("status code of the viewer's addition (%s)", added.body())
                    .isEqualTo(201);
            assertThat(listed(list)).as("what the viewer may change")
                    .containsExactly("2026-12-09 Owner's false", "2026-12-10 Viewer's true");
            assertThat(changeOthers.statusCode()).as("status code of changing the owner's annotation").isEqualTo(403);
            assertThat(json(changeOthers).get("code").asString()).as("code").isEqualTo("forbidden");
            assertThat(deleteOthers.statusCode()).as("status code of deleting the owner's annotation").isEqualTo(403);
            assertThat(changeOwn.statusCode()).as("status code of changing their own").isEqualTo(200);
            assertThat(deleteOwn.statusCode()).as("status code of deleting their own").isEqualTo(204);
            assertThat(listed(json(send("GET", annotations(), owner, null)).get("data"))).as("annotations left")
                    .containsExactly("2026-12-09 Owner's true");
        }

        @Test
        void shouldLetAnAdminChangeAndDeleteAnyAnnotation() throws IOException, InterruptedException {
            // GIVEN
            final String viewer = member("viewer");
            final String viewersAnnotation = json(add(viewer, "2026-12-10", "Viewer's")).get("id").asString();
            final String admin = member("admin");

            // WHEN
            final JsonNode list = json(send("GET", annotations(), admin, null)).get("data");
            final HttpResponse<String> changed = send("PATCH", annotations() + "/" + viewersAnnotation, admin,
                    JSON.writeValueAsString(Map.of("text", "Checked")));
            final HttpResponse<String> deleted = send("DELETE", annotations() + "/" + viewersAnnotation, admin, null);

            // THEN
            assertThat(listed(list)).as("what the admin may change").containsExactly("2026-12-10 Viewer's true");
            assertThat(changed.statusCode()).as("status code of the change").isEqualTo(200);
            assertThat(deleted.statusCode()).as("status code of the deletion").isEqualTo(204);
            assertThat(json(send("GET", annotations(), owner, null)).get("data").size()).as("annotations left")
                    .isZero();
        }

        @Test
        void shouldAnswerNotFoundForAnAnnotationOfAnotherSiteOrNoAnnotation() throws IOException, InterruptedException {
            // GIVEN
            final String other = createSite("other-" + UUID.randomUUID().toString().substring(0, 8) + ".example.com");
            final String othersAnnotation = json(send("POST", "/api/v1/sites/" + other + "/annotations", owner,
                    body("2026-12-09", "Other"))).get("id").asString();

            // WHEN
            final HttpResponse<String> changeWrongSite = send("PATCH", annotations() + "/" + othersAnnotation, owner,
                    JSON.writeValueAsString(Map.of("text", "Changed")));
            final HttpResponse<String> deleteWrongSite = send("DELETE", annotations() + "/" + othersAnnotation, owner,
                    null);
            final HttpResponse<String> unknown = send("DELETE", annotations() + "/" + UUID.randomUUID(), owner, null);
            final String viewer = member("viewer");
            final HttpResponse<String> viewerWrongSite = send("PATCH", annotations() + "/" + othersAnnotation, viewer,
                    JSON.writeValueAsString(Map.of("text", "Changed")));

            // THEN
            assertThat(changeWrongSite.statusCode()).as("status code of a change through another site").isEqualTo(404);
            assertThat(deleteWrongSite.statusCode()).as("status code of a deletion through another site")
                    .isEqualTo(404);
            assertThat(unknown.statusCode()).as("status code of an unknown annotation").isEqualTo(404);
            assertThat(viewerWrongSite.statusCode())
                    .as("status code of a viewer's change through another site, which must not reveal the annotation")
                    .isEqualTo(404);
            assertThat(json(unknown).get("code").asString()).as("code").isEqualTo("not_found");
            assertThat(listed(json(send("GET", "/api/v1/sites/" + other + "/annotations", owner, null)).get("data")))
                    .as("annotations of the other site").containsExactly("2026-12-09 Other true");
        }
    }

    private String createSite(final String hostname) throws IOException, InterruptedException {
        final HttpResponse<String> created = send("POST", "/api/v1/organizations/" + organization + "/sites", owner,
                JSON.writeValueAsString(Map.of("name", "Example", "timezone", "Europe/Berlin",
                        "hostnames", List.of(hostname))));
        assertThat(created.statusCode()).as("status code of creating the site (%s)", created.body()).isEqualTo(201);
        return json(created).get("id").asString();
    }

    private String annotations() {
        return "/api/v1/sites/" + site + "/annotations";
    }

    private HttpResponse<String> add(final String token, final String date, final String text)
            throws IOException, InterruptedException {
        return send("POST", annotations(), token, body(date, text));
    }

    private static String body(final String date, final String text) {
        return JSON.writeValueAsString(Map.of("date", date, "text", text));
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

    private static List<String> pointers(final JsonNode errors) {
        final List<String> pointers = new ArrayList<>();
        errors.forEach(error -> pointers.add(error.get("pointer").asString()));
        return pointers;
    }

    /** Each annotation as {@code date text editable}. */
    private static List<String> listed(final Iterable<JsonNode> annotations) {
        final List<String> listed = new ArrayList<>();
        annotations.forEach(annotation -> listed.add(annotation.get("date").asString() + " "
                + annotation.get("text").asString() + " " + annotation.get("editable").asBoolean()));
        return listed;
    }
}
