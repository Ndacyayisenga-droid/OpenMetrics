package com.openmetrics.teams;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.identity.TestIdentityProvider;
import com.openmetrics.plans.Feature;
import com.openmetrics.plans.TestPlans;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.HexFormat;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The Team API end to end: members and their roles, invitations and accepting them, with the rules of
 * {@link Teams}. That other organizations cannot reach them, and which role may call which operation, is checked by
 * {@code TenantIsolationIntegrationTests} and {@code RoleMatrixIntegrationTests}.
 *
 * <p>Emails are checked as the {@code email} jobs the Mail module queues. Requests commit in the server's threads, so
 * the users of the test provider, everything they created and the queued emails are deleted after each test.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
        // An SMTP server, so emails are queued; nothing listens there, and no test waits for a delivery.
        "spring.mail.host=localhost",
        "spring.mail.port=9",
        "openmetrics.teams.app-url=https://app.example.com/",
        "openmetrics.teams.max-open-invitations=3"})
class TeamsIntegrationTests extends AbstractIntegrationTest {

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
    private InvitationCleanup cleanup;

    private String suffix;

    private String owner;

    private UUID ownerId;

    private UUID organization;

    private String base;

    @BeforeEach
    void signUpOwner() throws IOException, InterruptedException {
        suffix = UUID.randomUUID().toString().substring(0, 8);
        owner = signedUp("ada-" + suffix + "@example.com", "Ada Lovelace");
        ownerId = UUID.fromString(json(send("GET", "/api/v1/me", owner, null)).get("id").asString());
        organization = UUID.fromString(json(send("GET", "/api/v1/organizations", owner, null))
                .get("data").get(0).get("id").asString());
        base = "/api/v1/organizations/" + organization;
    }

    @AfterEach
    void deleteUsersAndTheirData() {
        jdbc.update("DELETE FROM jobs WHERE type = 'email' AND payload->>'to' LIKE ?", "%-" + suffix + "@example.com");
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
    class Members {

        @Test
        void shouldListTheMembersOwnersFirst() throws IOException, InterruptedException {
            // GIVEN
            final Joined viewer = member("viewer", "Alan Turing");
            final Joined editor = member("editor", "Barbara Liskov");

            // WHEN
            final HttpResponse<String> listed = send("GET", base + "/members", viewer.token(), null);

            // THEN
            assertThat(listed.statusCode()).as("status code (%s)", listed.body()).isEqualTo(200);
            final JsonNode data = json(listed).get("data");
            assertThat(data.size()).as("members").isEqualTo(3);
            assertThat(data.get(0).get("user_id").asString()).as("first member").isEqualTo(ownerId.toString());
            assertThat(data.get(0).get("role").asString()).as("first role").isEqualTo("owner");
            assertThat(data.get(0).get("email").asString()).as("owner's email").isEqualTo("ada-" + suffix + "@example.com");
            assertThat(data.get(0).get("display_name").asString()).as("owner's name").isEqualTo("Ada Lovelace");
            assertThat(data.get(1).get("user_id").asString()).as("second member, by name").isEqualTo(viewer.id().toString());
            assertThat(data.get(2).get("user_id").asString()).as("third member").isEqualTo(editor.id().toString());
        }

        @Test
        void shouldLetAnAdminChangeARoleAndRecordIt() throws IOException, InterruptedException {
            // GIVEN
            final Joined admin = member("admin", "Grace Hopper");
            final Joined viewer = member("viewer", "Alan Turing");

            // WHEN
            final HttpResponse<String> changed = send("PATCH", base + "/members/" + viewer.id(), admin.token(),
                    "{\"role\":\"editor\"}");

            // THEN
            assertThat(changed.statusCode()).as("status code (%s)", changed.body()).isEqualTo(200);
            assertThat(json(changed).get("role").asString()).as("new role").isEqualTo("editor");
            assertThat(role(viewer.id())).as("stored role").isEqualTo("editor");
            final Map<String, Object> audit = jdbc.queryForMap("""
                    SELECT actor_id, details::text AS details FROM audit_log
                    WHERE action = 'member.role_changed' AND organization_id = ?""", organization);
            assertThat(audit.get("actor_id")).as("actor").isEqualTo(admin.id());
            assertThat(JSON.readTree((String) audit.get("details"))).as("details")
                    .isEqualTo(JSON.readTree("{\"user_id\":\"" + viewer.id() + "\",\"from\":\"viewer\",\"to\":\"editor\"}"));
        }

        @Test
        void shouldLetOnlyOwnersMakeOrChangeOwners() throws IOException, InterruptedException {
            // GIVEN
            final Joined admin = member("admin", "Grace Hopper");
            final Joined viewer = member("viewer", "Alan Turing");

            // WHEN
            final HttpResponse<String> promoted = send("PATCH", base + "/members/" + viewer.id(), admin.token(),
                    "{\"role\":\"owner\"}");
            final HttpResponse<String> demoted = send("PATCH", base + "/members/" + ownerId, admin.token(),
                    "{\"role\":\"viewer\"}");
            final HttpResponse<String> removed = send("DELETE", base + "/members/" + ownerId, admin.token(), null);

            // THEN
            for (final HttpResponse<String> refused : List.of(promoted, demoted, removed)) {
                assertThat(refused.statusCode()).as("status code (%s)", refused.body()).isEqualTo(403);
                assertThat(json(refused).get("code").asString()).as("reason code").isEqualTo("forbidden");
            }
            assertThat(role(viewer.id())).as("viewer's role").isEqualTo("viewer");
            assertThat(role(ownerId)).as("owner's role").isEqualTo("owner");

            // WHEN an owner makes the viewer an owner
            final HttpResponse<String> byOwner = send("PATCH", base + "/members/" + viewer.id(), owner,
                    "{\"role\":\"owner\"}");

            // THEN
            assertThat(byOwner.statusCode()).as("status code by the owner (%s)", byOwner.body()).isEqualTo(200);
            assertThat(role(viewer.id())).as("new owner's role").isEqualTo("owner");
        }

        @Test
        void shouldKeepTheLastOwner() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> demoted = send("PATCH", base + "/members/" + ownerId, owner,
                    "{\"role\":\"admin\"}");
            final HttpResponse<String> removed = send("DELETE", base + "/members/" + ownerId, owner, null);
            final HttpResponse<String> left = send("POST", base + "/leave", owner, null);

            // THEN
            for (final HttpResponse<String> refused : List.of(demoted, removed, left)) {
                assertThat(refused.statusCode()).as("status code (%s)", refused.body()).isEqualTo(409);
                assertThat(json(refused).get("code").asString()).as("reason code").isEqualTo("conflict");
            }
            assertThat(role(ownerId)).as("owner's role").isEqualTo("owner");

            // WHEN there is a second owner
            final Joined second = member("owner", "Grace Hopper");
            final HttpResponse<String> demotedNow = send("PATCH", base + "/members/" + ownerId, second.token(),
                    "{\"role\":\"admin\"}");

            // THEN
            assertThat(demotedNow.statusCode()).as("status code (%s)", demotedNow.body()).isEqualTo(200);
            final HttpResponse<String> lastLeaves = send("POST", base + "/leave", second.token(), null);
            assertThat(lastLeaves.statusCode()).as("status code of the last owner leaving").isEqualTo(409);
        }

        @Test
        void shouldRemoveAMemberAndLetMembersLeave() throws IOException, InterruptedException {
            // GIVEN
            final Joined admin = member("admin", "Grace Hopper");
            final Joined viewer = member("viewer", "Alan Turing");
            final Joined editor = member("editor", "Barbara Liskov");

            // WHEN
            final HttpResponse<String> removed = send("DELETE", base + "/members/" + viewer.id(), admin.token(), null);
            final HttpResponse<String> left = send("POST", base + "/leave", editor.token(), null);

            // THEN
            assertThat(removed.statusCode()).as("status code of removing (%s)", removed.body()).isEqualTo(204);
            assertThat(left.statusCode()).as("status code of leaving (%s)", left.body()).isEqualTo(204);
            assertThat(role(viewer.id())).as("removed member's role").isNull();
            assertThat(role(editor.id())).as("member who left").isNull();
            assertThat(send("GET", base, viewer.token(), null).statusCode()).as("organization for the removed member")
                    .isEqualTo(404);
            assertThat(jdbc.queryForList("SELECT action FROM audit_log WHERE organization_id = ? ORDER BY occurred_at",
                    String.class, organization)).as("audit actions").containsSubsequence("member.removed", "member.left");
            assertThat(send("DELETE", base + "/members/" + viewer.id(), admin.token(), null).statusCode())
                    .as("status code of removing again").isEqualTo(404);
        }
    }

    @Nested
    class Inviting {

        @Test
        void shouldWriteTheInvitationInTheInvitersLanguageWhenTheInviteeHasNoAccount()
                throws IOException, InterruptedException {
            // GIVEN the owner reads German
            assertThat(send("PATCH", "/api/v1/me", owner, "{\"locale\":\"de\"}").statusCode()).isEqualTo(200);

            // WHEN
            final HttpResponse<String> created = invite(owner, "lin-" + suffix + "@example.com", "editor");

            // THEN
            assertThat(created.statusCode()).as("status code (%s)", created.body()).isEqualTo(201);
            final JsonNode mail = email("lin-" + suffix + "@example.com");
            assertThat(mail.get("language").asString()).as("language").isEqualTo("de");
            assertThat(mail.get("variables").get("role").asString()).as("role").isEqualTo("Bearbeiter");
            assertThat(mail.get("variables").get("account_note").asString()).as("account note").contains("Konto");
            assertThat(mail.get("variables").get("link_expires").asString()).as("expiry").endsWith(" UTC")
                    .contains(". ");
        }

        @Test
        void shouldEmailALinkAndStoreOnlyTheTokensHash() throws IOException, InterruptedException {
            // WHEN
            final HttpResponse<String> created = invite(owner, "Grace-" + suffix + "@Example.com", "editor");

            // THEN
            assertThat(created.statusCode()).as("status code (%s)", created.body()).isEqualTo(201);
            final JsonNode invitation = json(created);
            final String email = "grace-" + suffix + "@example.com";
            assertThat(invitation.get("email").asString()).as("stored address").isEqualTo(email);
            assertThat(invitation.get("role").asString()).as("role").isEqualTo("editor");
            assertThat(invitation.get("status").asString()).as("status").isEqualTo("pending");
            assertThat(invitation.get("invited_by").asString()).as("inviter").isEqualTo("Ada Lovelace");

            final JsonNode mail = email(email);
            assertThat(mail.get("template").asString()).as("template").isEqualTo("invitation");
            final JsonNode variables = mail.get("variables");
            assertThat(variables.get("organization_name").asString()).as("organization").isEqualTo("Ada Lovelace");
            assertThat(variables.get("inviter").asString()).as("inviter").isEqualTo("Ada Lovelace");
            assertThat(variables.get("role").asString()).as("role in the email").isEqualTo("editor");
            assertThat(variables.get("accept_url").asString()).as("link")
                    .startsWith("https://app.example.com/invitations/accept#token=");
            assertThat(variables.get("account_note").asString()).as("account note").contains("create one");

            final String token = token(email);
            final byte[] stored = jdbc.queryForObject("SELECT token_hash FROM invitations WHERE id = ?::uuid",
                    byte[].class, invitation.get("id").asString());
            assertThat(HexFormat.of().formatHex(stored)).as("stored hash")
                    .isEqualTo(HexFormat.of().formatHex(Teams.hash(token)));
            assertThat(jdbc.queryForObject("SELECT details::text FROM audit_log WHERE action = 'member.invited' "
                    + "AND organization_id = ?", String.class, organization)).as("audit details")
                    .doesNotContain(email).contains("\"role\": \"editor\"");
        }

        @Test
        void shouldNotInviteAboveTheInvitersRole() throws IOException, InterruptedException {
            // GIVEN
            final Joined admin = member("admin", "Grace Hopper");

            // WHEN
            final HttpResponse<String> refused = invite(admin.token(), "alan-" + suffix + "@example.com", "owner");
            final HttpResponse<String> allowed = invite(admin.token(), "alan-" + suffix + "@example.com", "admin");

            // THEN
            assertThat(refused.statusCode()).as("status code of inviting an owner (%s)", refused.body()).isEqualTo(403);
            assertThat(allowed.statusCode()).as("status code of inviting an admin (%s)", allowed.body()).isEqualTo(201);
        }

        @Test
        void shouldRefuseMembersAndOpenInvitationsButReplaceExpiredOnes() throws IOException, InterruptedException {
            // GIVEN
            final String email = "alan-" + suffix + "@example.com";
            final String first = json(invite(owner, email, "viewer")).get("id").asString();

            // WHEN
            final HttpResponse<String> member = invite(owner, "ada-" + suffix + "@example.com", "viewer");
            final HttpResponse<String> again = invite(owner, email, "viewer");

            // THEN
            assertThat(member.statusCode()).as("status code of inviting a member (%s)", member.body()).isEqualTo(409);
            assertThat(again.statusCode()).as("status code of inviting again (%s)", again.body()).isEqualTo(409);

            // WHEN the first invitation has expired
            jdbc.update("UPDATE invitations SET expires_at = now() - interval '1 minute' WHERE id = ?::uuid", first);
            final HttpResponse<String> replaced = invite(owner, email, "editor");

            // THEN
            assertThat(replaced.statusCode()).as("status code of replacing (%s)", replaced.body()).isEqualTo(201);
            assertThat(jdbc.queryForObject("SELECT revoked_at IS NOT NULL FROM invitations WHERE id = ?::uuid",
                    Boolean.class, first)).as("first invitation revoked").isTrue();
        }

        @Test
        void shouldLimitTheOpenInvitations() throws IOException, InterruptedException {
            // GIVEN the test's limit of 3
            for (int i = 0; i < 3; i++) {
                assertThat(invite(owner, "person" + i + "-" + suffix + "@example.com", "viewer").statusCode())
                        .as("status code of invitation %d", i).isEqualTo(201);
            }

            // WHEN
            final HttpResponse<String> fourth = invite(owner, "person3-" + suffix + "@example.com", "viewer");

            // THEN
            assertThat(fourth.statusCode()).as("status code (%s)", fourth.body()).isEqualTo(409);
        }

        @Test
        void shouldCountMembersAndOpenInvitationsAgainstThePlan() throws IOException, InterruptedException {
            // GIVEN: a plan with two members, the owner one of them, and an open invitation
            new TestPlans(jdbc).onPlan(organization, Map.of(Feature.TEAM_MEMBERS, 2L));
            final HttpResponse<String> first = invite(owner, "first-" + suffix + "@example.com", "viewer");

            // WHEN
            final HttpResponse<String> second = invite(owner, "second-" + suffix + "@example.com", "viewer");

            // THEN
            assertThat(first.statusCode()).as("status code within the plan (%s)", first.body()).isEqualTo(201);
            assertThat(second.statusCode()).as("status code (%s)", second.body()).isEqualTo(409);
            assertThat(json(second).get("detail").asString()).as("detail").isEqualTo("Your plan allows at most 2 "
                    + "members, open invitations included: remove a member or revoke an invitation first.");
        }

        @Test
        void shouldListOpenInvitationsWithTheirStatus() throws IOException, InterruptedException {
            // GIVEN
            final String expired = json(invite(owner, "alan-" + suffix + "@example.com", "viewer")).get("id").asString();
            jdbc.update("UPDATE invitations SET expires_at = now() - interval '1 minute' WHERE id = ?::uuid", expired);
            final String pending = json(invite(owner, "grace-" + suffix + "@example.com", "editor")).get("id").asString();
            final String revoked = json(invite(owner, "barbara-" + suffix + "@example.com", "editor")).get("id").asString();
            send("DELETE", base + "/invitations/" + revoked, owner, null);

            // WHEN
            final JsonNode data = json(send("GET", base + "/invitations", owner, null)).get("data");

            // THEN
            assertThat(data.size()).as("open invitations").isEqualTo(2);
            assertThat(data.get(0).get("id").asString()).as("newest").isEqualTo(pending);
            assertThat(data.get(0).get("status").asString()).as("its status").isEqualTo("pending");
            assertThat(data.get(1).get("id").asString()).as("oldest").isEqualTo(expired);
            assertThat(data.get(1).get("status").asString()).as("its status").isEqualTo("expired");
        }

        @Test
        void shouldSendANewLinkWhenResentAndRefuseTheOldOne() throws IOException, InterruptedException {
            // GIVEN
            final String email = "grace-" + suffix + "@example.com";
            final String id = json(invite(owner, email, "editor")).get("id").asString();
            final String oldToken = token(email);
            jdbc.update("UPDATE invitations SET expires_at = now() - interval '1 minute' WHERE id = ?::uuid", id);

            // WHEN
            final HttpResponse<String> resent = send("POST", base + "/invitations/" + id + "/resend", owner, null);

            // THEN
            assertThat(resent.statusCode()).as("status code (%s)", resent.body()).isEqualTo(200);
            assertThat(json(resent).get("status").asString()).as("status").isEqualTo("pending");
            final String newToken = token(email);
            assertThat(newToken).as("new token").isNotEqualTo(oldToken);
            assertThat(describe(signedUp(email, "Grace Hopper"), oldToken).statusCode()).as("old link").isEqualTo(404);
            assertThat(describe(owner, newToken).statusCode()).as("new link").isEqualTo(200);
        }

        @Test
        void shouldLetOnlyOwnersResendAnOwnersInvitation() throws IOException, InterruptedException {
            // GIVEN
            final Joined admin = member("admin", "Grace Hopper");
            final String id = json(invite(owner, "alan-" + suffix + "@example.com", "owner")).get("id").asString();

            // WHEN
            final HttpResponse<String> byAdmin = send("POST", base + "/invitations/" + id + "/resend", admin.token(), null);

            // THEN
            assertThat(byAdmin.statusCode()).as("status code (%s)", byAdmin.body()).isEqualTo(403);
        }

        @Test
        void shouldRefuseARevokedInvitation() throws IOException, InterruptedException {
            // GIVEN
            final String email = "grace-" + suffix + "@example.com";
            final String id = json(invite(owner, email, "editor")).get("id").asString();
            final String token = token(email);

            // WHEN
            final HttpResponse<String> revoked = send("DELETE", base + "/invitations/" + id, owner, null);

            // THEN
            assertThat(revoked.statusCode()).as("status code (%s)", revoked.body()).isEqualTo(204);
            final String invitee = signedUp(email, "Grace Hopper");
            assertThat(accept(invitee, token).statusCode()).as("accepting a revoked invitation").isEqualTo(404);
            assertThat(send("DELETE", base + "/invitations/" + id, owner, null).statusCode()).as("revoking again")
                    .isEqualTo(404);
        }
    }

    @Nested
    class Accepting {

        @Test
        void shouldMakeTheInviteeAMemberWithTheRoleOnce() throws IOException, InterruptedException {
            // GIVEN
            final String email = "grace-" + suffix + "@example.com";
            final String id = json(invite(owner, email, "editor")).get("id").asString();
            final String token = token(email);
            final String invitee = signedUp(email, "Grace Hopper");

            // WHEN
            final HttpResponse<String> described = describe(invitee, token);
            final HttpResponse<String> accepted = accept(invitee, token);

            // THEN
            assertThat(described.statusCode()).as("status code of describing (%s)", described.body()).isEqualTo(200);
            assertThat(json(described).get("organization_name").asString()).as("organization").isEqualTo("Ada Lovelace");
            assertThat(json(described).get("role").asString()).as("role").isEqualTo("editor");
            assertThat(json(described).get("email").asString()).as("address").isEqualTo(email);
            assertThat(accepted.statusCode()).as("status code of accepting (%s)", accepted.body()).isEqualTo(200);
            assertThat(json(accepted).get("id").asString()).as("organization").isEqualTo(organization.toString());
            assertThat(json(accepted).get("role").asString()).as("role").isEqualTo("editor");
            final UUID inviteeId = UUID.fromString(json(send("GET", "/api/v1/me", invitee, null)).get("id").asString());
            assertThat(role(inviteeId)).as("stored role").isEqualTo("editor");
            assertThat(jdbc.queryForObject("SELECT accepted_by FROM invitations WHERE id = ?::uuid", UUID.class, id))
                    .as("accepted by").isEqualTo(inviteeId);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'member.joined' "
                    + "AND organization_id = ? AND actor_id = ?", Integer.class, organization, inviteeId))
                    .as("audit records").isEqualTo(1);

            // WHEN the link is used again
            final HttpResponse<String> again = accept(invitee, token);

            // THEN
            assertThat(again.statusCode()).as("status code of reusing (%s)", again.body()).isEqualTo(404);
        }

        @Test
        void shouldRefuseTheInviteeWhenThePlanHasNoRoomLeft() throws IOException, InterruptedException {
            // GIVEN: an invitation within a plan of two members, then a member added another way
            new TestPlans(jdbc).onPlan(organization, Map.of(Feature.TEAM_MEMBERS, 2L));
            final String email = "grace-" + suffix + "@example.com";
            assertThat(invite(owner, email, "viewer").statusCode()).as("status code of inviting").isEqualTo(201);
            member("viewer", "Alan Turing");
            final String invitee = signedUp(email, "Grace Hopper");

            // WHEN
            final HttpResponse<String> accepted = accept(invitee, token(email));

            // THEN
            assertThat(accepted.statusCode()).as("status code (%s)", accepted.body()).isEqualTo(409);
            assertThat(json(accepted).get("detail").asString()).as("detail").isEqualTo("The organization has as many "
                    + "members as its plan allows: ask an owner or admin to make room.");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM memberships WHERE organization_id = ?",
                    Integer.class, organization)).as("members").isEqualTo(2);
        }

        @Test
        void shouldRefuseAnotherAddress() throws IOException, InterruptedException {
            // GIVEN
            final String email = "grace-" + suffix + "@example.com";
            invite(owner, email, "editor");
            final String someoneElse = signedUp("mallory-" + suffix + "@example.com", "Mallory");

            // WHEN
            final HttpResponse<String> accepted = accept(someoneElse, token(email));

            // THEN
            assertThat(accepted.statusCode()).as("status code (%s)", accepted.body()).isEqualTo(403);
            assertThat(json(accepted).get("code").asString()).as("reason code").isEqualTo("forbidden");
            assertThat(send("GET", base, someoneElse, null).statusCode()).as("organization for them").isEqualTo(404);
        }

        @Test
        void shouldRefuseAnExpiredInvitation() throws IOException, InterruptedException {
            // GIVEN
            final String email = "grace-" + suffix + "@example.com";
            final String id = json(invite(owner, email, "editor")).get("id").asString();
            jdbc.update("UPDATE invitations SET expires_at = now() - interval '1 second' WHERE id = ?::uuid", id);
            final String invitee = signedUp(email, "Grace Hopper");

            // WHEN
            final HttpResponse<String> described = describe(invitee, token(email));
            final HttpResponse<String> accepted = accept(invitee, token(email));

            // THEN
            assertThat(described.statusCode()).as("status code of describing (%s)", described.body()).isEqualTo(404);
            assertThat(accepted.statusCode()).as("status code of accepting (%s)", accepted.body()).isEqualTo(404);
        }

        @Test
        void shouldRefuseAMember() throws IOException, InterruptedException {
            // GIVEN an invitation to an address that later joins another way
            final String email = "grace-" + suffix + "@example.com";
            invite(owner, email, "editor");
            final String invitee = signedUp(email, "Grace Hopper");
            final UUID inviteeId = UUID.fromString(json(send("GET", "/api/v1/me", invitee, null)).get("id").asString());
            jdbc.update("INSERT INTO memberships (organization_id, user_id, role) VALUES (?, ?, 'viewer')",
                    organization, inviteeId);

            // WHEN
            final HttpResponse<String> accepted = accept(invitee, token(email));

            // THEN
            assertThat(accepted.statusCode()).as("status code (%s)", accepted.body()).isEqualTo(409);
            assertThat(role(inviteeId)).as("role").isEqualTo("viewer");
        }
    }

    @Nested
    class Cleanup {

        @Test
        void shouldDeleteInvitationsThirtyDaysAfterTheyEnded() throws IOException, InterruptedException {
            // GIVEN
            final String old = json(invite(owner, "old-" + suffix + "@example.com", "viewer")).get("id").asString();
            final String open = json(invite(owner, "open-" + suffix + "@example.com", "viewer")).get("id").asString();
            final String recent = json(invite(owner, "recent-" + suffix + "@example.com", "viewer")).get("id").asString();
            jdbc.update("UPDATE invitations SET expires_at = now() - interval '31 days' WHERE id = ?::uuid", old);
            jdbc.update("UPDATE invitations SET revoked_at = now() - interval '29 days' WHERE id = ?::uuid", recent);

            // WHEN
            cleanup.deleteEnded();

            // THEN
            assertThat(jdbc.queryForList("SELECT id::text FROM invitations WHERE organization_id = ?", String.class,
                    organization)).as("invitations left").containsExactlyInAnyOrder(open, recent);
        }
    }

    /** A member of the organization. */
    private record Joined(UUID id, String token) {
    }

    private Joined member(final String role, final String name) throws IOException, InterruptedException {
        final String token = signedUp(name.toLowerCase().replace(' ', '-') + "-" + UUID.randomUUID().toString()
                .substring(0, 4) + "-" + suffix + "@example.com", name);
        final UUID id = UUID.fromString(json(send("GET", "/api/v1/me", token, null)).get("id").asString());
        jdbc.update("INSERT INTO memberships (organization_id, user_id, role) VALUES (?, ?, ?)", organization, id, role);
        return new Joined(id, token);
    }

    private @Nullable String role(final UUID userId) {
        return jdbc.queryForList("SELECT role FROM memberships WHERE organization_id = ? AND user_id = ?", String.class,
                organization, userId).stream().findFirst().orElse(null);
    }

    private HttpResponse<String> invite(final String token, final String email, final String role)
            throws IOException, InterruptedException {
        return send("POST", base + "/invitations", token, JSON.writeValueAsString(Map.of("email", email, "role", role)));
    }

    private HttpResponse<String> describe(final String token, final String invitation)
            throws IOException, InterruptedException {
        return send("POST", "/api/v1/invitations/describe", token, JSON.writeValueAsString(Map.of("token", invitation)));
    }

    private HttpResponse<String> accept(final String token, final String invitation)
            throws IOException, InterruptedException {
        return send("POST", "/api/v1/invitations/accept", token, JSON.writeValueAsString(Map.of("token", invitation)));
    }

    /** The newest email queued for an address, as its job payload. */
    private JsonNode email(final String address) {
        return JSON.readTree(jdbc.queryForList("SELECT payload::text FROM jobs WHERE type = 'email' "
                + "AND payload->>'to' = ? ORDER BY created_at DESC, id DESC", String.class, address).getFirst());
    }

    /** The token of the newest invitation link sent to an address. */
    private String token(final String address) {
        final String url = email(address).get("variables").get("accept_url").asString();
        return url.substring(url.indexOf("#token=") + 7);
    }

    /** Registers a verified user with the test provider and returns an access token for them. */
    private static String signedUp(final String email, final String name) {
        final String subject = "user-" + UUID.randomUUID();
        IDP.userinfo(subject, Map.of("sub", subject, "email", email, "email_verified", true, "name", name));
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
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        }
    }

    private static JsonNode json(final HttpResponse<String> response) {
        return JSON.readTree(response.body());
    }
}
