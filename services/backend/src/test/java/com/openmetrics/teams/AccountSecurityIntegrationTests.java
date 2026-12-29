package com.openmetrics.teams;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.identity.IdentityProviderAdmin;
import com.openmetrics.identity.IdentityProviderAdmin.IdentitySession;
import com.openmetrics.identity.TestIdentityProvider;
import com.openmetrics.plans.Feature;
import com.openmetrics.plans.TestPlans;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Account security (C5) end to end: organizations that require two-factor authentication, and the user's sessions
 * at the identity provider. The provider's admin API is replaced by {@link FakeIdentityProviderAdmin}, which knows
 * who has a second factor and which sessions exist. Without admin access configured, the default, the role matrix
 * and {@code OrganizationsIntegrationTests} cover the answers.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(AccountSecurityIntegrationTests.FakeAdminConfiguration.class)
class AccountSecurityIntegrationTests extends AbstractIntegrationTest {

    private static final TestIdentityProvider IDP = new TestIdentityProvider();

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @DynamicPropertySource
    static void identityProvider(final DynamicPropertyRegistry registry) {
        registry.add("openmetrics.identity.issuer", () -> TestIdentityProvider.ISSUER);
        registry.add("openmetrics.identity.audience", () -> TestIdentityProvider.AUDIENCE);
        registry.add("openmetrics.identity.jwk-set-uri", () -> IDP.url() + "/jwks");
        registry.add("openmetrics.identity.userinfo-uri", () -> IDP.url() + "/userinfo");
    }

    /** The identity provider's admin API, as far as these tests need it. */
    static final class FakeIdentityProviderAdmin implements IdentityProviderAdmin {

        /** The subjects with a second factor. */
        final Set<String> withSecondFactor = ConcurrentHashMap.newKeySet();

        /** The sessions by subject. */
        final Map<String, List<IdentitySession>> sessions = new ConcurrentHashMap<>();

        /** The sessions ended, in order. */
        final List<String> ended = new CopyOnWriteArrayList<>();

        @Override
        public InviteeAccount prepareInvitee(final String email) {
            return InviteeAccount.SELF_SERVICE;
        }

        @Override
        public SecondFactor secondFactor(final String subject) {
            return withSecondFactor.contains(subject) ? SecondFactor.SET_UP : SecondFactor.MISSING;
        }

        @Override
        public boolean managesSessions() {
            return true;
        }

        @Override
        public List<IdentitySession> sessions(final String subject) {
            return sessions.getOrDefault(subject, List.of());
        }

        @Override
        public void endSession(final String sessionId) {
            ended.add(sessionId);
        }
    }

    /**
     * Imported by this class only. Not a {@code @TestConfiguration}: the modules' own {@code @ComponentScan} would pick
     * that up for every test context, as this class is in a module's package.
     */
    static class FakeAdminConfiguration {

        @Bean
        @Primary
        FakeIdentityProviderAdmin fakeIdentityProviderAdmin() {
            return new FakeIdentityProviderAdmin();
        }
    }

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private FakeIdentityProviderAdmin admin;

    private Person owner;

    private UUID organization;

    private String base;

    /** A signed-up user: their subject at the provider, their access token and their ID. */
    private record Person(String subject, String token, UUID id) {
    }

    @BeforeEach
    void signUpOwner() throws IOException, InterruptedException {
        admin.withSecondFactor.clear();
        admin.sessions.clear();
        admin.ended.clear();
        owner = signedUp("Ada Lovelace");
        organization = UUID.fromString(json(send("GET", "/api/v1/organizations", owner.token(), null))
                .get("data").get(0).get("id").asString());
        base = "/api/v1/organizations/" + organization;
    }

    @AfterEach
    void deleteUsersAndTheirData() {
        final List<UUID> users = jdbc.queryForList("SELECT id FROM users WHERE idp_issuer = ?", UUID.class,
                TestIdentityProvider.ISSUER);
        for (final UUID user : users) {
            jdbc.update("DELETE FROM audit_log WHERE actor_id = ?", user);
            jdbc.update("""
                    DELETE FROM sites WHERE organization_id IN (SELECT organization_id FROM memberships WHERE user_id = ?)
                    """, user);
            jdbc.update("""
                    DELETE FROM organizations WHERE id IN (SELECT organization_id FROM memberships WHERE user_id = ?)
                    """, user);
        }
        jdbc.update("DELETE FROM users WHERE idp_issuer = ?", TestIdentityProvider.ISSUER);
    }

    @Nested
    class RequiringMfa {

        @Test
        void shouldRefuseAnOwnerWithoutASecondFactor() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> response = send("PATCH", base, owner.token(), "{\"require_mfa\":true}");

            // THEN
            assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(409);
            assertThat(json(response).get("detail").asString()).as("detail").contains("your own account");
            assertThat(requireMfa()).as("stored setting").isFalse();
        }

        @Test
        void shouldRefuseItWhenThePlanDoesNotIncludeIt() throws IOException, InterruptedException {
            // GIVEN: an owner with a second factor on a plan without the feature
            admin.withSecondFactor.add(owner.subject());
            new TestPlans(jdbc).onPlan(organization, Map.of(Feature.API_KEYS, 1L));

            // WHEN
            final HttpResponse<String> response = send("PATCH", base, owner.token(), "{\"require_mfa\":true}");
            final HttpResponse<String> off = send("PATCH", base, owner.token(), "{\"require_mfa\":false}");

            // THEN
            assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(409);
            assertThat(json(response).get("detail").asString()).as("detail")
                    .isEqualTo("Your plan does not include requiring two-factor authentication.");
            assertThat(requireMfa()).as("stored setting").isFalse();
            assertThat(off.statusCode()).as("status code of turning it off (%s)", off.body()).isEqualTo(200);
        }

        @Test
        void shouldLetAnOwnerWithASecondFactorRequireItAndRecordIt() throws IOException, InterruptedException {
            // GIVEN
            admin.withSecondFactor.add(owner.subject());

            // WHEN
            final HttpResponse<String> response = send("PATCH", base, owner.token(), "{\"require_mfa\":true}");
            final HttpResponse<String> again = send("PATCH", base, owner.token(), "{\"require_mfa\":true}");

            // THEN
            assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(200);
            assertThat(json(response).get("require_mfa").asBoolean()).as("require_mfa").isTrue();
            assertThat(again.statusCode()).as("status code of the same change (%s)", again.body()).isEqualTo(200);
            assertThat(requireMfa()).as("stored setting").isTrue();
            assertThat(jdbc.queryForList("""
                    SELECT details->>'require_mfa' FROM audit_log
                    WHERE action = 'organization.mfa_requirement_changed' AND organization_id = ? AND actor_id = ?
                    """, String.class, organization, owner.id())).as("audit records, one per change")
                    .containsExactly("true");

            // WHEN it is turned off again
            final HttpResponse<String> off = send("PATCH", base, owner.token(), "{\"require_mfa\":false}");

            // THEN
            assertThat(off.statusCode()).as("status code of turning it off (%s)", off.body()).isEqualTo(200);
            assertThat(requireMfa()).as("stored setting afterwards").isFalse();
            assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM audit_log WHERE action = 'organization.mfa_requirement_changed' AND organization_id = ?
                    """, Integer.class, organization)).as("audit records").isEqualTo(2);
        }

        @Test
        void shouldLetOnlyOwnersChangeIt() throws IOException, InterruptedException {
            // GIVEN
            final Person admin = member("admin");
            AccountSecurityIntegrationTests.this.admin.withSecondFactor.add(admin.subject());

            // WHEN
            final HttpResponse<String> response = send("PATCH", base, admin.token(), "{\"require_mfa\":true}");

            // THEN
            assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(403);
            assertThat(json(response).get("code").asString()).as("reason code").isEqualTo("forbidden");
        }

        @Test
        void shouldRefuseAMemberWithoutASecondFactorUntilTheySetOneUp() throws IOException, InterruptedException {
            // GIVEN: a site, and the organization requires two-factor authentication
            final HttpResponse<String> created = send("POST", base + "/sites", owner.token(), JSON.writeValueAsString(
                    Map.of("name", "Shop", "timezone", "Europe/Berlin",
                            "hostnames", List.of("shop-" + owner.id() + ".example.com"))));
            assertThat(created.statusCode()).as("status code of creating the site (%s)", created.body()).isEqualTo(201);
            final String site = json(created).get("id").asString();
            final Person without = member("viewer");
            final Person with = member("viewer");
            admin.withSecondFactor.add(owner.subject());
            admin.withSecondFactor.add(with.subject());
            requireMfaFor(organization);

            // WHEN
            final List<HttpResponse<String>> refused = List.of(
                    send("GET", base + "/sites", without.token(), null),
                    send("GET", "/api/v1/sites/" + site, without.token(), null),
                    send("GET", base + "/members", without.token(), null));

            // THEN
            for (final HttpResponse<String> response : refused) {
                assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(403);
                assertThat(json(response).get("code").asString()).as("reason code").isEqualTo("mfa_required");
            }
            assertThat(send("GET", base, without.token(), null).statusCode()).as("reading the organization")
                    .isEqualTo(200);
            assertThat(json(send("GET", base, without.token(), null)).get("require_mfa").asBoolean())
                    .as("require_mfa").isTrue();
            assertThat(send("GET", "/api/v1/organizations", without.token(), null).statusCode())
                    .as("listing the organizations").isEqualTo(200);
            assertThat(send("GET", "/api/v1/me", without.token(), null).statusCode()).as("reading the profile")
                    .isEqualTo(200);
            assertThat(send("GET", base + "/sites", with.token(), null).statusCode()).as("a member with a second factor")
                    .isEqualTo(200);
            assertThat(send("GET", "/api/v1/sites/" + site, owner.token(), null).statusCode())
                    .as("the owner with a second factor").isEqualTo(200);
        }

        @Test
        void shouldLetAMemberWithoutASecondFactorLeave() throws IOException, InterruptedException {
            // GIVEN
            final Person without = member("editor");
            requireMfaFor(organization);

            // WHEN
            final HttpResponse<String> left = send("POST", base + "/leave", without.token(), null);

            // THEN
            assertThat(left.statusCode()).as("status code (%s)", left.body()).isEqualTo(204);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM memberships WHERE organization_id = ? AND user_id = ?",
                    Integer.class, organization, without.id())).as("membership").isZero();
        }

        @Test
        void shouldNotAffectOtherOrganizations() throws IOException, InterruptedException {
            // GIVEN: the member's own organization does not require it, the shared one does
            final Person without = member("viewer");
            requireMfaFor(organization);
            final String own = json(send("GET", "/api/v1/organizations", without.token(), null)).get("data")
                    .valueStream().filter(org -> !org.get("id").asString().equals(organization.toString()))
                    .findFirst().orElseThrow().get("id").asString();

            // WHEN
            final HttpResponse<String> response = send("GET", "/api/v1/organizations/" + own + "/sites",
                    without.token(), null);

            // THEN
            assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(200);
        }
    }

    @Nested
    class Renaming {

        @Test
        void shouldLetAnOwnerRenameItWithoutSpacesAndRecordItWithoutTheName() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> response = send("PATCH", base, owner.token(), "{\"name\":\"  Acme Analytics \"}");
            final HttpResponse<String> again = send("PATCH", base, owner.token(), "{\"name\":\"Acme Analytics\"}");

            // THEN
            assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(200);
            assertThat(json(response).get("name").asString()).as("name").isEqualTo("Acme Analytics");
            assertThat(again.statusCode()).as("status code of the same name").isEqualTo(200);
            assertThat(jdbc.queryForObject("SELECT name FROM organizations WHERE id = ?", String.class, organization))
                    .as("stored name").isEqualTo("Acme Analytics");
            assertThat(jdbc.queryForList("""
                    SELECT details::text FROM audit_log WHERE organization_id = ? AND action = 'organization.renamed'
                    """, String.class, organization)).as("one record per change, without the name").containsExactly("{}");
        }

        @Test
        void shouldRenameAndRequireMfaInOneRequest() throws IOException, InterruptedException {
            // GIVEN
            admin.withSecondFactor.add(owner.subject());

            // WHEN
            final HttpResponse<String> response = send("PATCH", base, owner.token(),
                    "{\"name\":\"Acme Secure\",\"require_mfa\":true}");

            // THEN
            assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(200);
            assertThat(json(response).get("name").asString()).as("name").isEqualTo("Acme Secure");
            assertThat(json(response).get("require_mfa").asBoolean()).as("require_mfa").isTrue();
        }

        @Test
        void shouldRefuseABlankOrLongNameAndAnyoneButAnOwner() throws IOException, InterruptedException {
            // GIVEN
            final String before = jdbc.queryForObject("SELECT name FROM organizations WHERE id = ?", String.class,
                    organization);
            final Person admin = member("admin");

            // WHEN
            final HttpResponse<String> blank = send("PATCH", base, owner.token(), "{\"name\":\"   \"}");
            final HttpResponse<String> tooLong = send("PATCH", base, owner.token(),
                    "{\"name\":\"" + "a".repeat(101) + "\"}");
            final HttpResponse<String> byAdmin = send("PATCH", base, admin.token(), "{\"name\":\"Taken over\"}");

            // THEN
            assertThat(blank.statusCode()).as("blank (%s)", blank.body()).isEqualTo(422);
            assertThat(json(blank).get("errors").get(0).get("pointer").asString()).as("pointer").isEqualTo("/name");
            assertThat(tooLong.statusCode()).as("too long (%s)", tooLong.body()).isEqualTo(422);
            assertThat(byAdmin.statusCode()).as("admin (%s)", byAdmin.body()).isEqualTo(403);
            assertThat(jdbc.queryForObject("SELECT name FROM organizations WHERE id = ?", String.class, organization))
                    .as("name unchanged").isEqualTo(before);
        }
    }

    @Nested
    class Sessions {

        private static final IdentitySession CURRENT = new IdentitySession("s-current", "Safari",
                Instant.parse("2026-12-28T08:00:00Z"), Instant.parse("2026-12-28T09:00:00Z"));

        private static final IdentitySession LAPTOP = new IdentitySession("s-laptop", null,
                Instant.parse("2026-12-20T08:00:00Z"), Instant.parse("2026-12-21T09:00:00Z"));

        private static final IdentitySession PHONE = new IdentitySession("s-phone", "Firefox",
                Instant.parse("2026-12-10T08:00:00Z"), Instant.parse("2026-12-11T09:00:00Z"));

        @BeforeEach
        void giveTheOwnerSessions() {
            admin.sessions.put(owner.subject(), List.of(CURRENT, LAPTOP, PHONE));
        }

        @Test
        void shouldListTheCallersSessions() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> response = send("GET", "/api/v1/me/sessions", owner.token(), null);

            // THEN
            assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(200);
            assertThat(json(response)).as("sessions").isEqualTo(JSON.readTree("""
                    {"data":[
                      {"id":"s-current","device":"Safari","created_at":"2026-12-28T08:00:00Z","last_used_at":"2026-12-28T09:00:00Z"},
                      {"id":"s-laptop","device":null,"created_at":"2026-12-20T08:00:00Z","last_used_at":"2026-12-21T09:00:00Z"},
                      {"id":"s-phone","device":"Firefox","created_at":"2026-12-10T08:00:00Z","last_used_at":"2026-12-11T09:00:00Z"}
                    ]}"""));
        }

        @Test
        void shouldEndOneSessionAndRecordIt() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> response = send("DELETE", "/api/v1/me/sessions/s-laptop", owner.token(), null);

            // THEN
            assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(204);
            assertThat(admin.ended).as("ended sessions").containsExactly("s-laptop");
            assertThat(jdbc.queryForList("""
                    SELECT details->>'count' FROM audit_log
                    WHERE action = 'session.ended' AND actor_id = ? AND target_id = ? AND organization_id IS NULL
                    """, String.class, owner.id(), owner.id())).as("audit records").containsExactly("1");
        }

        @Test
        void shouldNotEndASessionOfSomeoneElse() throws IOException, InterruptedException {
            // GIVEN
            final Person other = signedUp("Alan Turing");

            // WHEN
            final HttpResponse<String> response = send("DELETE", "/api/v1/me/sessions/s-laptop", other.token(), null);

            // THEN
            assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(404);
            assertThat(admin.ended).as("ended sessions").isEmpty();
        }

        @Test
        void shouldEndEverySessionButTheOneToKeep() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> response = send("DELETE", "/api/v1/me/sessions?except=s-current", owner.token(),
                    null);

            // THEN
            assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(204);
            assertThat(admin.ended).as("ended sessions").containsExactly("s-laptop", "s-phone");
            assertThat(jdbc.queryForList("""
                    SELECT details->>'count' FROM audit_log WHERE action = 'session.ended' AND actor_id = ?
                    """, String.class, owner.id())).as("audit records").containsExactly("2");
        }

        @Test
        void shouldEndEverySessionWithoutOneToKeep() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> response = send("DELETE", "/api/v1/me/sessions", owner.token(), null);

            // THEN
            assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(204);
            assertThat(admin.ended).as("ended sessions").containsExactly("s-current", "s-laptop", "s-phone");
        }

        @Test
        void shouldRecordNothingWhenNoSessionIsEnded() throws IOException, InterruptedException {
            // GIVEN
            admin.sessions.put(owner.subject(), List.of(CURRENT));

            // WHEN
            final HttpResponse<String> response = send("DELETE", "/api/v1/me/sessions?except=s-current", owner.token(),
                    null);

            // THEN
            assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(204);
            assertThat(admin.ended).as("ended sessions").isEmpty();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'session.ended' AND actor_id = ?",
                    Integer.class, owner.id())).as("audit records").isZero();
        }

        @Test
        void shouldRefuseAnInvalidSessionId() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> response = send("DELETE", "/api/v1/me/sessions/" + "x".repeat(101), owner.token(),
                    null);

            // THEN
            assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(422);
            assertThat(json(response).get("code").asString()).as("reason code").isEqualTo("validation_failed");
            assertThat(admin.ended).as("ended sessions").isEmpty();
        }
    }

    private boolean requireMfa() {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT require_mfa FROM organizations WHERE id = ?",
                Boolean.class, organization));
    }

    private void requireMfaFor(final UUID organizationId) {
        jdbc.update("UPDATE organizations SET require_mfa = true WHERE id = ?", organizationId);
    }

    private Person member(final String role) throws IOException, InterruptedException {
        final Person person = signedUp("Grace Hopper");
        jdbc.update("INSERT INTO memberships (organization_id, user_id, role) VALUES (?, ?, ?)", organization,
                person.id(), role);
        return person;
    }

    private Person signedUp(final String name) throws IOException, InterruptedException {
        final String subject = "user-" + UUID.randomUUID();
        IDP.userinfo(subject, Map.of("sub", subject, "email", subject + "@example.com", "email_verified", true,
                "name", name));
        final String token = IDP.token(subject);
        final UUID id = UUID.fromString(json(send("GET", "/api/v1/me", token, null)).get("id").asString());
        return new Person(subject, token, id);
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
}
