package com.openmetrics.notifications;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.Jobs;
import com.openmetrics.identity.TestIdentityProvider;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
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
 * Notifications end to end (feature C8; contracts/openapi.yaml, Notifications tag): sending to owners, members or
 * users once per cause, by the channels each recipient chose and always by both for required kinds; the
 * notification centre, marking read, the settings, the team notifications and the cleanup. Emails are checked as the
 * {@code email} jobs the Mail module queues.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
        // An SMTP server, so emails are queued as jobs; nothing listens there.
        "spring.mail.host=localhost",
        "spring.mail.port=9",
        "openmetrics.notifications.app-url=https://app.example.com/"})
class NotificationsIntegrationTests extends AbstractIntegrationTest {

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
    private Notifications notifications;

    @Autowired
    private NotificationRepository repository;

    @Autowired
    private NotificationProperties properties;

    @Autowired
    private Jobs jobs;

    private String owner;

    private UUID ownerId;

    private String ownerEmail;

    private UUID organization;

    @BeforeEach
    void signUpOwner() throws IOException, InterruptedException {
        owner = signedUp("Ada Lovelace");
        final JsonNode me = json(send("GET", "/api/v1/me", owner, null));
        ownerId = UUID.fromString(me.get("id").asString());
        ownerEmail = me.get("email").asString();
        organization = UUID.fromString(json(send("GET", "/api/v1/organizations", owner, null))
                .get("data").get(0).get("id").asString());
    }

    @AfterEach
    void deleteUsersAndTheirData() {
        jdbc.update("""
                DELETE FROM jobs WHERE type = 'email'
                  AND lower(payload->>'to') IN (SELECT lower(email) FROM users WHERE idp_issuer = ?)
                """, TestIdentityProvider.ISSUER);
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
    class Sending {

        @Test
        void shouldSendToTheOwnersOnceByEmailAndInTheApp() throws Exception {
            // GIVEN a viewer besides the owner
            final String viewer = member("viewer");

            // WHEN a cause is sent twice
            final Notice notice = alert("alert:1");
            final int first = notifications.sendToOwners(notice);
            final int second = notifications.sendToOwners(notice);

            // THEN only the owner got it, once
            assertThat(first).as("recipients of the first send").isEqualTo(1);
            assertThat(second).as("recipients of the second send").isZero();
            final JsonNode list = notificationsOf(owner);
            assertThat(list.get("unread_count").asInt()).as("unread").isEqualTo(1);
            final JsonNode sent = list.get("data").get(0);
            assertThat(sent.get("kind").asString()).isEqualTo("alert_traffic");
            assertThat(sent.get("organization_id").asString()).isEqualTo(organization.toString());
            assertThat(sent.get("title").asString()).isEqualTo("Shop: visitors down 60%");
            assertThat(sent.get("link").asString()).isEqualTo("/?site=1");
            assertThat(sent.get("read_at").isNull()).as("unread").isTrue();
            assertThat(notificationsOf(viewer).get("data")).as("the viewer's").isEmpty();
            final List<JsonNode> emails = emails(ownerEmail);
            assertThat(emails).as("emails").hasSize(1);
            assertThat(emails.getFirst().get("template").asString()).isEqualTo("notification");
            assertThat(emails.getFirst().get("variables").get("link_url").asString())
                    .isEqualTo("https://app.example.com/?site=1");
            assertThat(emails.getFirst().get("variables").get("settings_url").asString())
                    .isEqualTo("https://app.example.com/settings?tab=notifications");
        }

        @Test
        void shouldSendToEveryMember() throws Exception {
            // GIVEN a viewer besides the owner
            final String viewer = member("viewer");

            // WHEN
            final int sent = notifications.sendToMembers(alert("alert:2"));

            // THEN
            assertThat(sent).isEqualTo(2);
            assertThat(notificationsOf(viewer).get("data")).as("the viewer's").hasSize(1);
        }

        @Test
        void shouldFollowTheChannelsTheUserChose() throws Exception {
            // GIVEN traffic alerts in the app only and goal alerts by email only
            assertThat(updateSettings(owner, List.of(setting("alert_traffic", false, true),
                    setting("alert_goal", true, false))).statusCode()).isEqualTo(200);

            // WHEN one of each is sent
            notifications.sendToOwners(alert("alert:3"));
            notifications.sendToOwners(Notice.of(NotificationKind.ALERT_GOAL, organization, "Shop: Signup below 5",
                    "Fewer conversions", null, "alert:4"));
            // AND the goal alert again
            notifications.sendToOwners(Notice.of(NotificationKind.ALERT_GOAL, organization, "Shop: Signup below 5",
                    "Fewer conversions", null, "alert:4"));

            // THEN the traffic alert is only in the app, and the goal alert was emailed once and is not in the app
            assertThat(notificationsOf(owner).get("data")).extracting(node -> node.get("kind").asString())
                    .containsExactly("alert_traffic");
            assertThat(emails(ownerEmail)).extracting(email -> email.get("variables").get("title").asString())
                    .containsExactly("Shop: Signup below 5");
            assertThat(emails(ownerEmail).getFirst().get("variables").get("link_url").asString())
                    .as("a notification without a link links to the app").isEqualTo("https://app.example.com/");
        }

        @Test
        void shouldSendNothingWhenBothChannelsAreOff() throws Exception {
            // GIVEN
            updateSettings(owner, List.of(setting("alert_traffic", false, false)));

            // WHEN
            final int sent = notifications.sendToOwners(alert("alert:5"));

            // THEN
            assertThat(sent).isZero();
            assertThat(notificationsOf(owner).get("data")).isEmpty();
            assertThat(emails(ownerEmail)).isEmpty();
        }

        @Test
        void shouldSendRequiredKindsByBothChannelsWhateverIsStored() throws Exception {
            // GIVEN a setting that turns the hard limit off, as written before it became required
            jdbc.update("INSERT INTO notification_settings (user_id, kind, email, in_app) VALUES (?, ?, false, false)",
                    ownerId, "usage_hard");

            // WHEN
            notifications.sendToOwners(Notice.of(NotificationKind.USAGE_HARD, organization, "Events refused",
                    "The grace period ended.", "/billing", "usage_hard:1"));

            // THEN
            assertThat(notificationsOf(owner).get("data")).hasSize(1);
            assertThat(emails(ownerEmail)).hasSize(1);
        }

        @Test
        void shouldSendAKindWithoutEmailOnlyInTheApp() throws Exception {
            // WHEN an invitation notification is sent to an address
            final int sent = notifications.sendToAddress(Notice.of(NotificationKind.TEAM_INVITED, organization,
                    "You're invited", "Accept with the link in the email.", null, "team_invited:1"),
                    ownerEmail.toUpperCase(java.util.Locale.ROOT));

            // THEN it is in the app, and no email is sent (the invitation has its own)
            assertThat(sent).isEqualTo(1);
            assertThat(notificationsOf(owner).get("data")).hasSize(1);
            assertThat(emails(ownerEmail)).isEmpty();
            assertThat(notifications.sendToAddress(alert("alert:6"), "nobody@example.org"))
                    .as("an address without a user").isZero();
        }

        @Test
        void shouldUseTheTemplateOfTheNotice() throws Exception {
            // WHEN
            notifications.send(Notice.of(NotificationKind.BILLING_ENDED, organization, "Ended", "Free plan now.",
                    "/billing", "billing_ended:1").withEmail(com.openmetrics.mail.EmailTemplate.BILLING_ENDED,
                    Map.of("organization_name", "Acme", "plan_name", "Free", "billing_url", "https://x.example/b")),
                    List.of(ownerId, UUID.randomUUID()));

            // THEN
            assertThat(emails(ownerEmail)).extracting(email -> email.get("template").asString())
                    .containsExactly("billing-ended");
        }
    }

    @Nested
    class InTheRecipientsLanguage {

        @Test
        void shouldStoreAndEmailEachRecipientsLanguage() throws Exception {
            // GIVEN the owner reads German, another member English
            jdbc.update("UPDATE users SET locale = 'de-DE' WHERE id = ?", ownerId);
            final String other = signedUp("Grace Hopper");
            final JsonNode otherMe = json(send("GET", "/api/v1/me", other, null));
            final UUID otherId = UUID.fromString(otherMe.get("id").asString());
            final Notice notice = Notice.localized(NotificationKind.ALERT_TRAFFIC, organization, "/?site=1",
                    "alert:language", language -> Notice.Content.of(language.text("Visitors down", "Besucher gesunken"),
                            language.text("Fewer visitors.", "Weniger Besucher.")));

            // WHEN
            notifications.send(notice, List.of(ownerId, otherId));

            // THEN each sees and gets their own language
            assertThat(notificationsOf(owner).get("data").get(0).get("title").asString())
                    .isEqualTo("Besucher gesunken");
            assertThat(notificationsOf(other).get("data").get(0).get("title").asString()).isEqualTo("Visitors down");
            final JsonNode german = emails(ownerEmail).getFirst();
            assertThat(german.get("language").asString()).isEqualTo("de");
            assertThat(german.get("variables").get("title").asString()).isEqualTo("Besucher gesunken");
            assertThat(german.get("variables").get("body").asString()).isEqualTo("Weniger Besucher.");
            final JsonNode english = emails(otherMe.get("email").asString()).getFirst();
            assertThat(english.get("language").asString()).isEqualTo("en");
            assertThat(english.get("variables").get("title").asString()).isEqualTo("Visitors down");
        }

        @Test
        void shouldRefuseANoticeWithoutEveryLanguage() {
            // THEN
            assertThatIllegalArgumentException().isThrownBy(() -> new Notice(NotificationKind.ALERT_TRAFFIC,
                    organization, Map.of(com.openmetrics.mail.Language.EN, Notice.Content.of("t", "b")), null, "k",
                    null));
        }
    }

    @Nested
    class Centre {

        @Test
        void shouldMarkListedOrAllNotificationsRead() throws Exception {
            // GIVEN three notifications of the owner and one of another user
            for (int i = 0; i < 3; i++) {
                notifications.sendToOwners(alert("centre:" + i));
            }
            final String other = signedUp("Grace Hopper");
            final UUID otherId = UUID.fromString(json(send("GET", "/api/v1/me", other, null)).get("id").asString());
            notifications.send(alert("centre:other"), List.of(otherId));
            final JsonNode list = notificationsOf(owner);
            assertThat(list.get("data")).extracting(node -> node.get("title").asString()).hasSize(3);
            final String newest = list.get("data").get(0).get("id").asString();
            final String othersId = notificationsOf(other).get("data").get(0).get("id").asString();

            // WHEN the owner marks the newest and the other user's read
            assertThat(read(owner, Map.of("ids", List.of(newest, othersId))).statusCode()).isEqualTo(204);

            // THEN only the owner's is read
            final JsonNode after = notificationsOf(owner);
            assertThat(after.get("unread_count").asInt()).isEqualTo(2);
            assertThat(after.get("data").get(0).get("read_at").isNull()).as("newest read").isFalse();
            assertThat(notificationsOf(other).get("unread_count").asInt()).as("the other user's").isEqualTo(1);

            // WHEN all are marked read
            assertThat(read(owner, Map.of("all", true)).statusCode()).isEqualTo(204);

            // THEN
            assertThat(notificationsOf(owner).get("unread_count").asInt()).isZero();
            assertThat(notificationsOf(other).get("unread_count").asInt()).as("the other user's").isEqualTo(1);
        }

        @Test
        void shouldRefuseAReadRequestWithoutExactlyOneChoice() throws Exception {
            assertThat(read(owner, Map.of()).statusCode()).as("neither").isEqualTo(422);
            assertThat(read(owner, Map.of("ids", List.of())).statusCode()).as("no ids").isEqualTo(422);
            assertThat(read(owner, Map.of("all", false)).statusCode()).as("all false").isEqualTo(422);
            assertThat(read(owner, Map.of("all", true, "ids", List.of(UUID.randomUUID().toString()))).statusCode())
                    .as("both").isEqualTo(422);
        }

        @Test
        void shouldShowAtMostFiftyNewestFirst() throws Exception {
            // GIVEN 52 notifications, the last sent newest
            for (int i = 0; i < 52; i++) {
                notifications.sendToOwners(Notice.of(NotificationKind.ALERT_TRAFFIC, organization, "Alert " + i,
                        "Body", null, "many:" + i));
            }

            // WHEN
            final JsonNode list = notificationsOf(owner);

            // THEN
            assertThat(list.get("data")).hasSize(NotificationsController.LIMIT);
            assertThat(list.get("data").get(0).get("title").asString()).isEqualTo("Alert 51");
            assertThat(list.get("unread_count").asInt()).as("all unread are counted").isEqualTo(52);
        }

        @Test
        void shouldDeleteNotificationsOlderThanTheRetention() throws Exception {
            // GIVEN one old and one new notification
            notifications.sendToOwners(alert("old"));
            notifications.sendToOwners(alert("new"));
            jdbc.update("UPDATE notifications SET created_at = ? WHERE user_id = ? AND dedupe_key = 'old'",
                    Timestamp.from(Instant.now().minus(91, ChronoUnit.DAYS)), ownerId);

            // WHEN
            final int deleted = new NotificationCleanup(repository, properties, jobs,
                    Clock.fixed(Instant.now(), ZoneOffset.UTC)).deleteOld();

            // THEN
            assertThat(deleted).isGreaterThanOrEqualTo(1);
            assertThat(jdbc.queryForList("SELECT dedupe_key FROM notifications WHERE user_id = ?", String.class,
                    ownerId)).containsExactly("new");
        }
    }

    @Nested
    class Settings {

        @Test
        void shouldListEveryKindWithItsDefaults() throws Exception {
            // WHEN
            final HttpResponse<String> response = send("GET", "/api/v1/me/notification-settings", owner, null);

            // THEN
            assertThat(response.statusCode()).isEqualTo(200);
            final List<String> rows = new ArrayList<>();
            json(response).get("settings").forEach(row -> rows.add(row.get("kind").asString() + " "
                    + row.get("email").asBoolean() + " " + row.get("in_app").asBoolean() + " "
                    + row.get("required").asBoolean()));
            assertThat(rows).containsExactly(
                    "usage_soft true true false",
                    "usage_grace true true false",
                    "usage_hard true true true",
                    "billing_trial_ending true true true",
                    "billing_early_access_ending true true true",
                    "billing_payment_failed true true true",
                    "billing_ended true true true",
                    "team_invited false true false",
                    "team_role_changed true true false",
                    "alert_traffic true true false",
                    "alert_goal true true false",
                    "suspension true true true");
        }

        @Test
        void shouldChangeTheKindsListedAndKeepTheOthers() throws Exception {
            // WHEN
            final HttpResponse<String> first = updateSettings(owner, List.of(setting("usage_soft", false, true)));
            final HttpResponse<String> second = updateSettings(owner, List.of(setting("alert_goal", true, false)));

            // THEN
            assertThat(first.statusCode()).isEqualTo(200);
            assertThat(second.statusCode()).isEqualTo(200);
            final JsonNode settings = json(second).get("settings");
            assertThat(find(settings, "usage_soft").get("email").asBoolean()).as("kept").isFalse();
            assertThat(find(settings, "alert_goal").get("in_app").asBoolean()).as("changed").isFalse();
            assertThat(find(settings, "alert_traffic").get("email").asBoolean()).as("default").isTrue();
        }

        @Test
        void shouldRefuseTurningOffARequiredKindOrEmailingAKindWithoutEmail() throws Exception {
            assertThat(updateSettings(owner, List.of(setting("usage_hard", true, false))).statusCode())
                    .as("required in the app").isEqualTo(422);
            assertThat(updateSettings(owner, List.of(setting("billing_ended", false, true))).statusCode())
                    .as("required by email").isEqualTo(422);
            assertThat(updateSettings(owner, List.of(setting("billing_ended", true, true))).statusCode())
                    .as("required, both on").isEqualTo(200);
            assertThat(updateSettings(owner, List.of(setting("team_invited", true, true))).statusCode())
                    .as("no email for invitations").isEqualTo(422);
            assertThat(updateSettings(owner, List.of(setting("alert_goal", true, true),
                    setting("alert_goal", false, true))).statusCode()).as("a kind twice").isEqualTo(422);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM notification_settings WHERE user_id = ?",
                    Integer.class, ownerId)).as("only the valid request was stored").isEqualTo(1);
        }
    }

    @Nested
    class Team {

        @Test
        void shouldTellAMemberWhoseRoleChanged() throws Exception {
            // GIVEN a viewer
            final String viewer = member("viewer");
            final String viewerId = json(send("GET", "/api/v1/me", viewer, null)).get("id").asString();

            // WHEN the owner makes them an editor
            final HttpResponse<String> changed = send("PATCH", "/api/v1/organizations/" + organization + "/members/"
                    + viewerId, owner, JSON.writeValueAsString(Map.of("role", "editor")));

            // THEN
            assertThat(changed.statusCode()).as("status code (%s)", changed.body()).isEqualTo(200);
            final JsonNode sent = notificationsOf(viewer).get("data").get(0);
            assertThat(sent.get("kind").asString()).isEqualTo("team_role_changed");
            assertThat(sent.get("body").asString()).isEqualTo(
                    "You were a viewer of " + organizationName() + " and are an editor now.");
            assertThat(notificationsOf(owner).get("data")).as("the owner's").isEmpty();
        }

        @Test
        void shouldTellAnExistingUserInTheAppWhenInvited() throws Exception {
            // GIVEN a user of another organization
            final String other = signedUp("Grace Hopper");
            final String otherEmail = json(send("GET", "/api/v1/me", other, null)).get("email").asString();

            // WHEN the owner invites their address
            final HttpResponse<String> invited = send("POST", "/api/v1/organizations/" + organization
                    + "/invitations", owner, JSON.writeValueAsString(Map.of("email", otherEmail, "role", "editor")));

            // THEN the invitation is in their notification centre
            assertThat(invited.statusCode()).as("status code (%s)", invited.body()).isEqualTo(201);
            final JsonNode sent = notificationsOf(other).get("data").get(0);
            assertThat(sent.get("kind").asString()).isEqualTo("team_invited");
            assertThat(sent.get("title").asString()).isEqualTo("You're invited to " + organizationName());
        }
    }

    private String organizationName() {
        return jdbc.queryForObject("SELECT name FROM organizations WHERE id = ?", String.class, organization);
    }

    private Notice alert(final String key) {
        return Notice.of(NotificationKind.ALERT_TRAFFIC, organization, "Shop: visitors down 60%",
                "Shop had 8 visitors.", "/?site=1", key);
    }

    private static Map<String, Object> setting(final String kind, final boolean email, final boolean inApp) {
        return Map.of("kind", kind, "email", email, "in_app", inApp);
    }

    private static JsonNode find(final JsonNode settings, final String kind) {
        for (final JsonNode row : settings) {
            if (row.get("kind").asString().equals(kind)) {
                return row;
            }
        }
        throw new AssertionError("No setting of " + kind);
    }

    private JsonNode notificationsOf(final String token) throws IOException, InterruptedException {
        final HttpResponse<String> response = send("GET", "/api/v1/me/notifications", token, null);
        assertThat(response.statusCode()).as("status code of listNotifications (%s)", response.body())
                .isEqualTo(200);
        return json(response);
    }

    private HttpResponse<String> read(final String token, final Map<String, Object> body)
            throws IOException, InterruptedException {
        return send("POST", "/api/v1/me/notifications/read", token, JSON.writeValueAsString(body));
    }

    private HttpResponse<String> updateSettings(final String token, final List<Map<String, Object>> settings)
            throws IOException, InterruptedException {
        return send("PUT", "/api/v1/me/notification-settings", token,
                JSON.writeValueAsString(Map.of("settings", settings)));
    }

    /** The emails queued for an address, oldest first: template and variables. */
    private List<JsonNode> emails(final String address) {
        return jdbc.queryForList("""
                SELECT payload::text FROM jobs WHERE type = 'email' AND payload->>'to' = ? ORDER BY created_at, id
                """, String.class, address).stream().map(JSON::readTree).toList();
    }

    /** Signs up another user and makes them a member of {@link #organization} with the role. */
    private String member(final String role) throws IOException, InterruptedException {
        final String token = signedUp("Grace Hopper");
        final UUID user = UUID.fromString(json(send("GET", "/api/v1/me", token, null)).get("id").asString());
        jdbc.update("INSERT INTO memberships (organization_id, user_id, role) VALUES (?, ?, ?)", organization, user,
                role);
        return token;
    }

    private static String signedUp(final String name) {
        final String subject = "user-" + UUID.randomUUID();
        IDP.userinfo(subject, Map.of("sub", subject, "email", subject + "@example.com", "email_verified", true,
                "name", name));
        return IDP.token(subject);
    }

    private HttpResponse<String> send(final String method, final String path, final String token,
            final @Nullable String body) throws IOException, InterruptedException {
        final HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + token)
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body));
        if (!"GET".equals(method)) {
            builder.header("Idempotency-Key", UUID.randomUUID().toString());
        }
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        }
    }

    private static JsonNode json(final HttpResponse<String> response) {
        return JSON.readTree(response.body());
    }
}
