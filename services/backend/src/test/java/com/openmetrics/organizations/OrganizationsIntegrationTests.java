package com.openmetrics.organizations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.ValidationFailedAssertions;
import com.openmetrics.identity.TestIdentityProvider;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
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
 * The personal organization created at sign-up, {@code GET /api/v1/organizations} and {@code /{id}}, and the
 * {@link Authorization} decisions against PostgreSQL. Users sign in through a {@link TestIdentityProvider}.
 *
 * <p>Requests commit their data in the server's threads, so every test uses its own users, and the users of the
 * test provider and their organizations are deleted after each test.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class OrganizationsIntegrationTests extends AbstractIntegrationTest {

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

    @Autowired
    private Authorization authorization;

    @AfterEach
    void deleteUsersAndTheirOrganizations() {
        jdbc.update("DELETE FROM audit_log WHERE actor_id IN (SELECT id FROM users WHERE idp_issuer = ?)",
                TestIdentityProvider.ISSUER);
        jdbc.update("""
                DELETE FROM organizations WHERE id IN (
                    SELECT m.organization_id FROM memberships m JOIN users u ON u.id = m.user_id WHERE u.idp_issuer = ?)
                """, TestIdentityProvider.ISSUER);
        jdbc.update("DELETE FROM users WHERE idp_issuer = ?", TestIdentityProvider.ISSUER);
    }

    /** Registers a verified user with the test provider and returns an access token for them. */
    private static String signedUp(final String name) {
        final String subject = "user-" + UUID.randomUUID();
        IDP.userinfo(subject, Map.of("sub", subject, "email", subject + "@example.com", "email_verified", true,
                "name", name));
        return IDP.token(subject);
    }

    private HttpResponse<String> get(final String path, final String token) throws IOException, InterruptedException {
        final HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Authorization", "Bearer " + token)
                .GET()
                .build();
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        }
    }

    private HttpResponse<String> post(final String path, final String token, final String body)
            throws IOException, InterruptedException {
        final HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        }
    }

    private HttpResponse<String> patch(final String path, final String token, final String body)
            throws IOException, InterruptedException {
        final HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .method("PATCH", HttpRequest.BodyPublishers.ofString(body))
                .build();
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        }
    }

    private static JsonNode json(final HttpResponse<String> response) {
        return JSON.readTree(response.body());
    }

    private UUID userId(final String token) throws IOException, InterruptedException {
        return UUID.fromString(json(get("/api/v1/me", token)).get("id").asString());
    }

    private UUID organization(final String name) {
        return jdbc.queryForObject("INSERT INTO organizations (name) VALUES (?) RETURNING id", UUID.class, name);
    }

    private void member(final UUID organization, final UUID user, final OrganizationRole role) {
        jdbc.update("INSERT INTO memberships (organization_id, user_id, role) VALUES (?, ?, ?)",
                organization, user, role.value());
    }

    private static List<String> names(final JsonNode page) {
        return page.get("data").valueStream().map(organization -> organization.get("name").asString()).toList();
    }

    @Nested
    class PersonalOrganization {

        @Test
        void shouldCreateItWithTheUserAsOwnerOnTheFirstRequest() throws IOException, InterruptedException {
            // GIVEN
            final String token = signedUp("Ada Lovelace");

            // WHEN
            final HttpResponse<String> response = get("/api/v1/organizations", token);

            // THEN
            assertThat(response.statusCode()).as("status code").isEqualTo(200);
            final JsonNode page = json(response);
            assertThat(names(page)).as("organizations").containsExactly("Ada Lovelace");
            assertThat(page.get("data").get(0).get("role").asString()).as("role").isEqualTo("owner");
            assertThat(page.get("data").get(0).get("created_at").asString()).as("created_at").isNotBlank();
            assertThat(page.get("next_cursor").isNull()).as("no next page").isTrue();
        }

        @Test
        void shouldCreateOnlyOne() throws IOException, InterruptedException {
            // GIVEN
            final String token = signedUp("Ada Lovelace");
            final UUID user = userId(token);

            // WHEN
            get("/api/v1/me", token);
            get("/api/v1/organizations", token);

            // THEN
            assertThat(jdbc.queryForObject("SELECT count(*) FROM memberships WHERE user_id = ?", Integer.class, user))
                    .as("memberships of the user").isEqualTo(1);
        }
    }

    @Nested
    class ListOrganizations {

        @Test
        void shouldListOnlyTheCallersOrganizations() throws IOException, InterruptedException {
            // GIVEN
            final String ada = signedUp("Ada Lovelace");
            final String grace = signedUp("Grace Hopper");
            get("/api/v1/me", grace);

            // WHEN
            final HttpResponse<String> response = get("/api/v1/organizations", ada);

            // THEN
            assertThat(names(json(response))).as("Ada's organizations").containsExactly("Ada Lovelace");
        }

        @Test
        void shouldPageThroughTheOrganizationsSortedByName() throws IOException, InterruptedException {
            // GIVEN
            final String token = signedUp("Bletchley");
            final UUID user = userId(token);
            member(organization("Colossus"), user, OrganizationRole.VIEWER);
            member(organization("Analytical Engine"), user, OrganizationRole.ADMIN);

            // WHEN
            final JsonNode first = json(get("/api/v1/organizations?limit=2", token));
            final JsonNode second = json(get("/api/v1/organizations?limit=2&cursor=" + first.get("next_cursor").asString(),
                    token));

            // THEN
            assertThat(names(first)).as("first page").containsExactly("Analytical Engine", "Bletchley");
            assertThat(first.get("data").valueStream().map(organization -> organization.get("role").asString()))
                    .as("roles on the first page").containsExactly("admin", "owner");
            assertThat(names(second)).as("second page").containsExactly("Colossus");
            assertThat(second.get("next_cursor").isNull()).as("no page after the second").isTrue();
        }

        @Test
        void shouldRejectAnInvalidCursor() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> response = get("/api/v1/organizations?cursor=not-a-cursor", signedUp("Ada"));

            // THEN
            assertThat(response.statusCode()).as("status code").isEqualTo(422);
            final JsonNode problem = json(response);
            ValidationFailedAssertions.assertValidationFailed(response.body());
            assertThat(problem.get("errors").get(0).get("pointer").asString()).as("pointer").isEqualTo("#/query/cursor");
        }

        @Test
        void shouldRejectALimitAboveTheMaximum() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> response = get("/api/v1/organizations?limit=101", signedUp("Ada"));

            // THEN
            assertThat(response.statusCode()).as("status code").isEqualTo(422);
            final JsonNode errors = ValidationFailedAssertions.assertValidationFailed(response.body());
            assertThat(errors.size()).as("number of errors").isOne();
            assertThat(List.of(errors.get(0).get("pointer").asString(), errors.get(0).get("code").asString(),
                    errors.get(0).get("detail").asString())).as("field error")
                    .containsExactly("#/query/limit", "out_of_range", "limit must be at most 100.");
        }

        @Test
        void shouldRefuseARequestWithoutAToken() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> response;
            try (HttpClient client = HttpClient.newHttpClient()) {
                response = client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/organizations"))
                        .GET().build(), HttpResponse.BodyHandlers.ofString());
            }

            // THEN
            assertThat(response.statusCode()).as("status code").isEqualTo(401);
        }
    }

    @Nested
    class CreateOrganization {

        @Test
        void shouldCreateAnOrganizationOwnedByTheCallerAndRecordIt() throws IOException, InterruptedException {
            // GIVEN
            final String token = signedUp("Ada Lovelace");
            final UUID user = userId(token);

            // WHEN
            final HttpResponse<String> response = post("/api/v1/organizations", token, "{\"name\":\"  Client Ltd \"}");

            // THEN
            assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(201);
            final JsonNode organization = json(response);
            assertThat(organization.get("name").asString()).as("name").isEqualTo("Client Ltd");
            assertThat(organization.get("role").asString()).as("role").isEqualTo("owner");
            assertThat(response.headers().firstValue("Location")).as("location")
                    .hasValue("/api/v1/organizations/" + organization.get("id").asString());
            assertThat(names(json(get("/api/v1/organizations", token)))).as("organizations")
                    .containsExactly("Ada Lovelace", "Client Ltd");
            assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM audit_log WHERE action = 'organization.created' AND actor_id = ?
                      AND organization_id = ?::uuid AND target_id = ?::uuid""", Integer.class, user,
                    organization.get("id").asString(), organization.get("id").asString())).as("audit records").isEqualTo(1);
        }

        @Test
        void shouldRefuseABlankName() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> response = post("/api/v1/organizations", signedUp("Ada"), "{\"name\":\"   \"}");

            // THEN
            assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(422);
            assertThat(json(response).get("errors").get(0).get("pointer").asString()).as("pointer").isEqualTo("/name");
        }

        @Test
        void shouldLimitTheOrganizationsAUserOwns() throws IOException, InterruptedException {
            // GIVEN a user who owns their personal organization and 19 more, and is an admin elsewhere
            final String token = signedUp("Ada Lovelace");
            final UUID user = userId(token);
            for (int i = 1; i < OrganizationCreation.MAX_OWNED; i++) {
                member(organization("Client " + i), user, OrganizationRole.OWNER);
            }
            member(organization("Bletchley"), user, OrganizationRole.ADMIN);

            // WHEN
            final HttpResponse<String> response = post("/api/v1/organizations", token, "{\"name\":\"One more\"}");

            // THEN
            assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(409);
            assertThat(json(response).get("code").asString()).as("code").isEqualTo("conflict");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM organizations WHERE name = 'One more'", Integer.class))
                    .as("organizations created").isZero();

            // WHEN one is handed over
            jdbc.update("UPDATE memberships SET role = 'admin' WHERE user_id = ? AND organization_id = "
                    + "(SELECT id FROM organizations WHERE name = 'Client 1' ORDER BY id DESC LIMIT 1)", user);

            // THEN
            assertThat(post("/api/v1/organizations", token, "{\"name\":\"One more\"}").statusCode())
                    .as("status code below the limit").isEqualTo(201);
        }
    }

    @Nested
    class UpdateOrganization {

        @Test
        void shouldRefuseToRequireMfaWithoutAdminAccessToTheProvider() throws IOException, InterruptedException {
            // GIVEN
            final String token = signedUp("Ada Lovelace");
            final String organization = json(get("/api/v1/organizations", token)).get("data").get(0).get("id")
                    .asString();

            // WHEN
            final HttpResponse<String> response = patch("/api/v1/organizations/" + organization, token,
                    "{\"require_mfa\":true}");

            // THEN
            assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(409);
            assertThat(json(response).get("code").asString()).as("reason code").isEqualTo("conflict");
            assertThat(json(response).get("detail").asString()).as("detail").contains("cannot check");
            assertThat(json(get("/api/v1/organizations/" + organization, token)).get("require_mfa").asBoolean())
                    .as("require_mfa").isFalse();
        }

        @Test
        void shouldRefuseAnEmptyChange() throws IOException, InterruptedException {
            // GIVEN
            final String token = signedUp("Ada Lovelace");
            final String organization = json(get("/api/v1/organizations", token)).get("data").get(0).get("id")
                    .asString();

            // WHEN
            final HttpResponse<String> response = patch("/api/v1/organizations/" + organization, token, "{}");

            // THEN
            assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(422);
        }

        @Test
        void shouldLetMembersInWhenSecondFactorsCannotBeChecked() throws IOException, InterruptedException {
            // GIVEN: the setting was turned on while admin access was configured, and is gone now
            final String token = signedUp("Ada Lovelace");
            final String organization = json(get("/api/v1/organizations", token)).get("data").get(0).get("id")
                    .asString();
            jdbc.update("UPDATE organizations SET require_mfa = true WHERE id = ?::uuid", organization);

            // WHEN
            final HttpResponse<String> response = get("/api/v1/organizations/" + organization + "/sites", token);

            // THEN
            assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(200);
        }
    }

    @Nested
    class GetOrganization {

        @Test
        void shouldReturnAnOrganizationOfTheCallerWithTheirRole() throws IOException, InterruptedException {
            // GIVEN
            final String token = signedUp("Ada Lovelace");
            final UUID user = userId(token);
            final UUID shared = organization("Analytical Engine");
            member(shared, user, OrganizationRole.VIEWER);

            // WHEN
            final HttpResponse<String> response = get("/api/v1/organizations/" + shared, token);

            // THEN
            assertThat(response.statusCode()).as("status code").isEqualTo(200);
            final JsonNode organization = json(response);
            assertThat(organization.get("id").asString()).as("id").isEqualTo(shared.toString());
            assertThat(organization.get("name").asString()).as("name").isEqualTo("Analytical Engine");
            assertThat(organization.get("role").asString()).as("role").isEqualTo("viewer");
        }

        @Test
        void shouldAnswerNotFoundForAnotherUsersOrganization() throws IOException, InterruptedException {
            // GIVEN
            final String ada = signedUp("Ada Lovelace");
            final String grace = signedUp("Grace Hopper");
            final String gracesOrganization = json(get("/api/v1/organizations", grace)).get("data").get(0).get("id").asString();

            // WHEN
            final HttpResponse<String> response = get("/api/v1/organizations/" + gracesOrganization, ada);

            // THEN
            assertThat(response.statusCode()).as("status code").isEqualTo(404);
            assertThat(json(response).get("code").asString()).as("code").isEqualTo("not_found");
        }

        @Test
        void shouldAnswerNotFoundForAnUnknownOrganization() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> response = get("/api/v1/organizations/" + UUID.randomUUID(), signedUp("Ada"));

            // THEN
            assertThat(response.statusCode()).as("status code").isEqualTo(404);
        }
    }

    @Nested
    class MigrationForExistingUsers {

        private UUID existingUser(final String email, final String displayName) {
            return jdbc.queryForObject("""
                    INSERT INTO users (idp_issuer, idp_subject, email, display_name) VALUES (?, ?, ?, ?) RETURNING id
                    """, UUID.class, TestIdentityProvider.ISSUER, "user-" + UUID.randomUUID(), email, displayName);
        }

        private String personalOrganizationName(final UUID user) {
            return jdbc.queryForObject("""
                    SELECT o.name FROM organizations o JOIN memberships m ON m.organization_id = o.id
                    WHERE m.user_id = ? AND m.role = 'owner'
                    """, String.class, user);
        }

        @Test
        void shouldGiveUsersWithoutAnOrganizationOneNamedLikeTheApplicationDoes() throws IOException {
            // GIVEN: users created before the backend created personal organizations
            final UUID named = existingUser("ada@example.com", "Ada Lovelace");
            final UUID unnamed = existingUser("grace@example.com", null);
            final UUID withoutLocalPart = existingUser("@example.com", null);
            final UUID alreadyMember = existingUser("alan@example.com", "Alan Turing");
            member(organization("Bletchley"), alreadyMember, OrganizationRole.ADMIN);
            final String migration;
            try (InputStream script = getClass().getResourceAsStream("/db/postgres/V9__create_personal_organizations.sql")) {
                migration = new String(script.readAllBytes(), StandardCharsets.UTF_8);
            }

            // WHEN
            jdbc.execute(migration);

            // THEN
            assertThat(personalOrganizationName(named)).as("with a display name")
                    .isEqualTo(PersonalOrganizations.nameFor("Ada Lovelace", "ada@example.com"));
            assertThat(personalOrganizationName(unnamed)).as("without a display name")
                    .isEqualTo(PersonalOrganizations.nameFor(null, "grace@example.com"));
            assertThat(personalOrganizationName(withoutLocalPart)).as("without a usable name")
                    .isEqualTo(PersonalOrganizations.nameFor(null, "@example.com"));
            assertThat(jdbc.queryForObject("SELECT count(*) FROM memberships WHERE user_id = ?", Integer.class, alreadyMember))
                    .as("memberships of a user who already had an organization").isEqualTo(1);
        }
    }

    @Nested
    class Authorizing {

        private UUID user;

        private UUID organization;

        private void memberAs(final OrganizationRole role) throws IOException, InterruptedException {
            user = userId(signedUp("Ada Lovelace"));
            organization = organization("Analytical Engine");
            member(organization, user, role);
        }

        @Test
        void shouldReturnTheMembershipWhenTheRoleAllowsTheAction() throws IOException, InterruptedException {
            // GIVEN
            memberAs(OrganizationRole.ADMIN);

            // WHEN
            final Membership membership = authorization.authorize(user, organization, OrganizationRole::canManageSite);

            // THEN
            assertThat(membership).as("membership").isEqualTo(new Membership(organization, user, OrganizationRole.ADMIN));
        }

        @Test
        void shouldRefuseAMemberWhoseRoleDoesNotAllowTheAction() throws IOException, InterruptedException {
            // GIVEN
            memberAs(OrganizationRole.ADMIN);

            // WHEN / THEN
            assertThatThrownBy(() -> authorization.authorize(user, organization, OrganizationRole::canManageOrganization))
                    .as("admin managing the organization").isInstanceOf(PermissionDeniedException.class);
        }

        @Test
        void shouldTreatANonMemberAsIfTheOrganizationDidNotExist() throws IOException, InterruptedException {
            // GIVEN
            memberAs(OrganizationRole.OWNER);
            final UUID other = organization("Difference Engine");

            // WHEN / THEN
            assertThatThrownBy(() -> authorization.authorize(user, other, OrganizationRole::canReadSite)).as("non-member")
                    .isInstanceOf(OrganizationNotFoundException.class);
            assertThatThrownBy(() -> authorization.authorize(user, UUID.randomUUID(), OrganizationRole::canReadSite)).as("unknown organization")
                    .isInstanceOf(OrganizationNotFoundException.class);
            jdbc.update("DELETE FROM organizations WHERE id = ?", other);
        }

        @Test
        void shouldLetAViewerReadSites() throws IOException, InterruptedException {
            // GIVEN
            memberAs(OrganizationRole.VIEWER);

            // WHEN
            final Membership membership = authorization.authorize(user, organization, OrganizationRole::canReadSite);

            // THEN
            assertThat(membership.role()).as("role").isEqualTo(OrganizationRole.VIEWER);
        }
    }
}
