package com.openmetrics.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.ValidationFailedAssertions;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code /api/v1/me} with the OIDC resource server: token validation against a {@link TestIdentityProvider},
 * profile creation and refresh from its userinfo endpoint, and the problem details of refused requests.
 *
 * <p>Users are not rolled back (the requests run in the server's threads), so every test uses its own random
 * subject and the users are deleted after each test.
 */
class MeControllerTests {

    private static final TestIdentityProvider IDP = new TestIdentityProvider();

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static HttpResponse<String> send(final HttpRequest request) throws IOException, InterruptedException {
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        }
    }

    private static void identityProvider(final DynamicPropertyRegistry registry) {
        registry.add("openmetrics.identity.issuer", () -> TestIdentityProvider.ISSUER);
        registry.add("openmetrics.identity.audience", () -> TestIdentityProvider.AUDIENCE);
        registry.add("openmetrics.identity.jwk-set-uri", () -> IDP.url() + "/jwks");
        registry.add("openmetrics.identity.userinfo-uri", () -> IDP.url() + "/userinfo");
        registry.add("openmetrics.identity.account-management-url", () -> "https://issuer.test/ui/console/users/me");
    }

    @Nested
    @SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
    class InRoleAll extends AbstractIntegrationTest {

        @DynamicPropertySource
        static void properties(final DynamicPropertyRegistry registry) {
            identityProvider(registry);
        }

        @LocalServerPort
        private int port;

        @Autowired
        private JdbcTemplate jdbc;

        private String subject;

        @BeforeEach
        void newSubject() {
            subject = "user-" + UUID.randomUUID();
        }

        /** The requests commit their users and personal organizations, and other integration tests share the database. */
        @AfterEach
        void deleteUsers() {
            jdbc.update("""
                    DELETE FROM organizations WHERE id IN (
                        SELECT m.organization_id FROM memberships m JOIN users u ON u.id = m.user_id WHERE u.idp_issuer = ?)
                    """, TestIdentityProvider.ISSUER);
            jdbc.update("DELETE FROM users WHERE idp_issuer = ?", TestIdentityProvider.ISSUER);
        }

        private HttpResponse<String> getMe(final @Nullable String token) throws IOException, InterruptedException {
            final HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/me")).GET();
            if (token != null) {
                request.header("Authorization", "Bearer " + token);
            }
            return send(request.build());
        }

        /**
         * Makes the stored profile two hours old, older than the refresh interval. The users table keeps
         * updated_at current with a trigger, so the update runs with triggers switched off for its session.
         */
        private void backdate(final @Nullable String alsoSet) {
            final String set = "updated_at = now() - interval '2 hours'" + (alsoSet == null ? "" : ", " + alsoSet);
            jdbc.execute((ConnectionCallback<Void>) connection -> {
                try (Statement statement = connection.createStatement()) {
                    statement.execute("SET session_replication_role = replica");
                    try (PreparedStatement update = connection.prepareStatement(
                            "UPDATE users SET " + set + " WHERE idp_subject = ?")) {
                        update.setString(1, subject);
                        assertThat(update.executeUpdate()).as("backdated profiles").isEqualTo(1);
                    } finally {
                        statement.execute("SET session_replication_role = DEFAULT");
                    }
                }
                return null;
            });
        }

        private HttpResponse<String> updateMe(final String token, final String body)
                throws IOException, InterruptedException {
            return send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/me"))
                    .header("Authorization", "Bearer " + token).header("Content-Type", "application/json")
                    .method("PATCH", HttpRequest.BodyPublishers.ofString(body)).build());
        }

        @Nested
        class UpdatingTheLanguage {

            @Test
            void shouldStoreTheChosenLanguage() throws IOException, InterruptedException {
                // GIVEN
                verifiedUser("ada@example.com", "Ada Lovelace");
                getMe(IDP.token(subject));

                // WHEN
                final HttpResponse<String> response = updateMe(IDP.token(subject), "{\"locale\":\"en\"}");

                // THEN
                assertThat(response.statusCode()).as("status code").isEqualTo(200);
                assertThat(JSON.readTree(response.body()).get("locale").asString()).as("answered locale").isEqualTo("en");
                assertThat(JSON.readTree(getMe(IDP.token(subject)).body()).get("locale").asString())
                        .as("locale read again").isEqualTo("en");
                assertThat(jdbc.queryForObject("SELECT locale FROM users WHERE idp_subject = ?", String.class, subject))
                        .as("stored locale").isEqualTo("en");
            }

            @Test
            void shouldKeepTheChosenLanguageWhenTheProfileIsRefreshed() throws IOException, InterruptedException {
                // GIVEN: the provider says de-DE, the user chooses English
                verifiedUser("ada@example.com", "Ada Lovelace");
                updateMe(IDP.token(subject), "{\"locale\":\"en\"}");
                backdate(null);

                // WHEN
                final HttpResponse<String> response = getMe(IDP.token(subject));

                // THEN
                assertThat(JSON.readTree(response.body()).get("locale").asString()).as("locale after a refresh").isEqualTo("en");
            }

            @Test
            void shouldChangeNothingWithoutSettings() throws IOException, InterruptedException {
                verifiedUser("ada@example.com", "Ada Lovelace");

                final HttpResponse<String> response = updateMe(IDP.token(subject), "{}");

                assertThat(response.statusCode()).as("status code").isEqualTo(200);
                assertThat(JSON.readTree(response.body()).get("locale").asString()).as("locale").isEqualTo("de-DE");
            }

            @Test
            void shouldRefuseALanguageTheAppDoesNotHave() throws IOException, InterruptedException {
                verifiedUser("ada@example.com", "Ada Lovelace");
                getMe(IDP.token(subject));

                final HttpResponse<String> response = updateMe(IDP.token(subject), "{\"locale\":\"fr\"}");

                assertThat(response.statusCode()).as("status code").isEqualTo(422);
                assertThat(jdbc.queryForObject("SELECT locale FROM users WHERE idp_subject = ?", String.class, subject))
                        .as("stored locale").isEqualTo("de-DE");
            }

            @Test
            void shouldRefuseUnknownMembers() throws IOException, InterruptedException {
                verifiedUser("ada@example.com", "Ada Lovelace");

                final HttpResponse<String> response = updateMe(IDP.token(subject), "{\"email\":\"eve@example.com\"}");

                assertThat(response.statusCode()).as("status code").isEqualTo(422);
            }
        }

        private void verifiedUser(final String email, final String name) {
            IDP.userinfo(subject, Map.of("sub", subject, "email", email, "email_verified", true, "name", name, "locale", "de-DE"));
        }

        @Nested
        class WithAValidToken {

            @Test
            void shouldCreateTheProfileOnTheFirstRequest() throws IOException, InterruptedException {
                // GIVEN
                verifiedUser("ada@example.com", "Ada Lovelace");

                // WHEN
                final HttpResponse<String> response = getMe(IDP.token(subject));

                // THEN
                assertThat(response.statusCode()).as("status code").isEqualTo(200);
                final JsonNode body = JSON.readTree(response.body());
                assertThat(body.get("email").asString()).as("email").isEqualTo("ada@example.com");
                assertThat(body.get("display_name").asString()).as("display name").isEqualTo("Ada Lovelace");
                assertThat(body.get("locale").asString()).as("locale from the provider").isEqualTo("de-DE");
                assertThat(body.get("account_management_url").asString()).as("account page")
                        .isEqualTo("https://issuer.test/ui/console/users/me");
                assertThat(body.get("created_at").asString()).as("created_at").isNotBlank();
                final Map<String, Object> row = jdbc.queryForMap(
                        "SELECT id, idp_issuer FROM users WHERE idp_subject = ?", subject);
                assertThat(row.get("id").toString()).as("stored user ID").isEqualTo(body.get("id").asString());
                assertThat(row.get("idp_issuer")).as("stored issuer").isEqualTo(TestIdentityProvider.ISSUER);
            }

            @Test
            void shouldReuseTheStoredProfile() throws IOException, InterruptedException {
                // GIVEN
                verifiedUser("ada@example.com", "Ada Lovelace");
                final String firstId = JSON.readTree(getMe(IDP.token(subject)).body()).get("id").asString();

                // WHEN
                final HttpResponse<String> response = getMe(IDP.token(subject));

                // THEN
                assertThat(JSON.readTree(response.body()).get("id").asString()).as("same user").isEqualTo(firstId);
                assertThat(IDP.userinfoCalls(subject)).as("userinfo calls").isEqualTo(1);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE idp_subject = ?", Integer.class, subject))
                        .as("profiles for the subject").isEqualTo(1);
            }

            @Test
            void shouldRefreshAStaleProfileFromTheProvider() throws IOException, InterruptedException {
                // GIVEN
                verifiedUser("ada@example.com", "Ada Lovelace");
                getMe(IDP.token(subject));
                backdate("locale = 'fr'");
                verifiedUser("ada@new.example.com", "Ada King");

                // WHEN
                final HttpResponse<String> response = getMe(IDP.token(subject));

                // THEN
                final JsonNode body = JSON.readTree(response.body());
                assertThat(body.get("email").asString()).as("refreshed email").isEqualTo("ada@new.example.com");
                assertThat(body.get("display_name").asString()).as("refreshed name").isEqualTo("Ada King");
                assertThat(body.get("locale").asString()).as("locale chosen in Open Metrics is kept").isEqualTo("fr");
            }

            @Test
            void shouldUseTheStoredProfileWhenTheProviderIsDownDuringARefresh() throws IOException, InterruptedException {
                // GIVEN
                verifiedUser("ada@example.com", "Ada Lovelace");
                getMe(IDP.token(subject));
                backdate(null);
                IDP.failUserinfo(subject);

                // WHEN
                final HttpResponse<String> response = getMe(IDP.token(subject));

                // THEN
                assertThat(response.statusCode()).as("status code").isEqualTo(200);
                assertThat(JSON.readTree(response.body()).get("email").asString()).as("stored email").isEqualTo("ada@example.com");
            }

            @Test
            void shouldAnswerServiceUnavailableWhenTheProviderIsDownOnTheFirstRequest() throws IOException, InterruptedException {
                // GIVEN
                IDP.failUserinfo(subject);

                // WHEN
                final HttpResponse<String> response = getMe(IDP.token(subject));

                // THEN
                assertThat(response.statusCode()).as("status code").isEqualTo(503);
                assertThat(response.headers().firstValue("Retry-After")).as("Retry-After").isPresent();
                assertProblem(response, "service_unavailable");
                assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE idp_subject = ?", Integer.class, subject))
                        .as("no profile created").isZero();
            }

            @Test
            void shouldRefuseAnAccountWithAnUnverifiedEmail() throws IOException, InterruptedException {
                // GIVEN
                IDP.userinfo(subject, Map.of("sub", subject, "email", "ada@example.com", "email_verified", false));

                // WHEN
                final HttpResponse<String> response = getMe(IDP.token(subject));

                // THEN
                assertThat(response.statusCode()).as("status code").isEqualTo(403);
                assertProblem(response, "forbidden");
            }

            @Test
            void shouldFallBackToEnglishForAnInvalidLocale() throws IOException, InterruptedException {
                // GIVEN
                IDP.userinfo(subject, Map.of("sub", subject, "email", "ada@example.com", "email_verified", true,
                        "locale", "not a locale"));

                // WHEN
                final HttpResponse<String> response = getMe(IDP.token(subject));

                // THEN
                final JsonNode body = JSON.readTree(response.body());
                assertThat(body.get("locale").asString()).as("locale").isEqualTo("en");
                assertThat(body.get("display_name").isNull()).as("no name from the provider").isTrue();
            }
        }

        @Nested
        class WithoutAValidToken {

            @Test
            void shouldRefuseARequestWithoutToken() throws IOException, InterruptedException {
                // WHEN
                final HttpResponse<String> response = getMe(null);

                // THEN
                assertThat(response.statusCode()).as("status code").isEqualTo(401);
                assertThat(response.headers().firstValue("WWW-Authenticate")).as("WWW-Authenticate").hasValue("Bearer");
                assertProblem(response, "unauthenticated");
            }

            @Test
            void shouldRefuseAWriteRequestWithoutToken() throws IOException, InterruptedException {
                // WHEN
                final HttpResponse<String> response = send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/me"))
                        .DELETE()
                        .header("Idempotency-Key", "9b3c7f0e-delete-me")
                        .build());

                // THEN
                assertThat(response.statusCode()).as("status code").isEqualTo(401);
                assertThat(response.headers().firstValue("WWW-Authenticate")).as("WWW-Authenticate").hasValue("Bearer");
                assertProblem(response, "unauthenticated");
            }

            @Test
            void shouldRefuseAPublicTrackingKey() throws IOException, InterruptedException {
                // WHEN
                final HttpResponse<String> response = getMe("om_pk_7Hq2Lx9RtV4mNc8Ws3Jd");

                // THEN
                assertThat(response.statusCode()).as("status code").isEqualTo(401);
                assertThat(response.headers().firstValue("WWW-Authenticate")).as("WWW-Authenticate")
                        .hasValueSatisfying(value -> assertThat(value).contains("invalid_token"));
                assertProblem(response, "unauthenticated");
            }

            @Test
            void shouldRefuseATokenForAnotherAudience() throws IOException, InterruptedException {
                // GIVEN
                verifiedUser("ada@example.com", "Ada");
                final String token = IDP.token(subject, TestIdentityProvider.ISSUER, List.of("another-project"),
                        Duration.ofMinutes(5), IDP.key());

                // WHEN / THEN
                assertRefused(getMe(token));
            }

            @Test
            void shouldRefuseAnIdToken() throws IOException, InterruptedException {
                // GIVEN: an ID token from the same provider, with the project in its audience.
                verifiedUser("ada@example.com", "Ada");

                // WHEN / THEN
                assertRefused(getMe(IDP.idToken(subject)));
            }

            @Test
            void shouldRefuseATokenFromAnotherIssuer() throws IOException, InterruptedException {
                // GIVEN
                final String token = IDP.token(subject, "https://evil.test", List.of(TestIdentityProvider.AUDIENCE),
                        Duration.ofMinutes(5), IDP.key());

                // WHEN / THEN
                assertRefused(getMe(token));
            }

            @Test
            void shouldRefuseAnExpiredToken() throws IOException, InterruptedException {
                // GIVEN
                final String token = IDP.token(subject, TestIdentityProvider.ISSUER, List.of(TestIdentityProvider.AUDIENCE),
                        Duration.ofMinutes(-10), IDP.key());

                // WHEN / THEN
                assertRefused(getMe(token));
            }

            @Test
            void shouldRefuseATokenSignedWithAnUnknownKey() throws IOException, InterruptedException {
                // GIVEN
                final String token = IDP.token(subject, TestIdentityProvider.ISSUER, List.of(TestIdentityProvider.AUDIENCE),
                        Duration.ofMinutes(5), TestIdentityProvider.foreignKey());

                // WHEN / THEN
                assertRefused(getMe(token));
            }

            private void assertRefused(final HttpResponse<String> response) {
                assertThat(response.statusCode()).as("status code").isEqualTo(401);
                assertProblem(response, "unauthenticated");
                assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE idp_subject = ?", Integer.class, subject))
                        .as("no profile created").isZero();
            }
        }

        @Nested
        class OtherEndpoints {

            @Test
            void shouldRejectParametersThatViolateTheContract() throws IOException, InterruptedException {
                // GIVEN: the contract allows only visible ASCII characters in Idempotency-Key.
                final HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/me"))
                        .DELETE()
                        .header("Authorization", "Bearer " + IDP.token(subject))
                        .header("Idempotency-Key", "not valid")
                        .build();

                // WHEN
                final HttpResponse<String> response = send(request);

                // THEN
                assertThat(response.statusCode()).as("status code for an invalid Idempotency-Key").isEqualTo(422);
                assertProblem(response, "validation_failed");
            }

            @Test
            void shouldServeTheHealthEndpointWithoutToken() throws IOException, InterruptedException {
                // WHEN
                final HttpResponse<String> response = send(HttpRequest.newBuilder(
                        URI.create("http://localhost:" + port + "/actuator/health")).GET().build());

                // THEN
                assertThat(response.statusCode()).as("status code").isEqualTo(200);
            }
        }
    }

    @Nested
    @SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = "openmetrics.role=ingest")
    class InRoleIngest extends AbstractIntegrationTest {

        @LocalServerPort
        private int port;

        @Test
        void shouldNotServeTheMeEndpoints() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> response = send(HttpRequest.newBuilder(
                    URI.create("http://localhost:" + port + "/api/v1/me")).GET().build());

            // THEN
            assertThat(response.statusCode()).as("status code of /api/v1/me in role ingest").isEqualTo(404);
        }

        @Test
        void shouldNotServeWriteRequestsToTheApi() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> response = send(HttpRequest.newBuilder(
                    URI.create("http://localhost:" + port + "/api/v1/me")).DELETE().build());

            // THEN
            assertThat(response.statusCode()).as("status code of DELETE /api/v1/me in role ingest").isEqualTo(404);
        }
    }

    private static void assertProblem(final HttpResponse<String> response, final String code) {
        assertThat(response.headers().firstValue("Content-Type")).as("content type")
                .hasValueSatisfying(type -> assertThat(type).startsWith("application/problem+json"));
        final JsonNode body = JSON.readTree(response.body());
        assertThat(body.get("type").asString()).as("type").isEqualTo("https://docs.open-metrics.com/problems/" + code);
        assertThat(body.get("code").asString()).as("code").isEqualTo(code);
        if ("validation_failed".equals(code)) {
            ValidationFailedAssertions.assertValidationFailed(response.body());
        }
        assertThat(body.get("status").asInt()).as("status member").isEqualTo(response.statusCode());
        assertThat(body.get("title").asString()).as("title").isNotBlank();
    }
}
