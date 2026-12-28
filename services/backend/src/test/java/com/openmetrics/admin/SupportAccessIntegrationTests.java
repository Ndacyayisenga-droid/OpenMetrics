package com.openmetrics.admin;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.identity.TestIdentityProvider;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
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
 * Consented support access and suspensions end to end (feature C9): owners grant and revoke access in the customer
 * API; staff read a site's analytics through the Admin API only while a grant covers it, and every view is in the
 * customer's audit log; staff suspend and lift event collection, and the owners are notified.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class SupportAccessIntegrationTests extends AbstractIntegrationTest {

    private static final TestIdentityProvider IDP = new TestIdentityProvider();

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final String STAFF_AUDIENCE = "staff-project";

    private static final String ROLES = "urn:zitadel:iam:org:project:roles";

    @DynamicPropertySource
    static void identityProviders(final DynamicPropertyRegistry registry) {
        registry.add("openmetrics.identity.issuer", () -> TestIdentityProvider.ISSUER);
        registry.add("openmetrics.identity.audience", () -> TestIdentityProvider.AUDIENCE);
        registry.add("openmetrics.identity.jwk-set-uri", () -> IDP.url() + "/jwks");
        registry.add("openmetrics.identity.userinfo-uri", () -> IDP.url() + "/userinfo");
        registry.add("openmetrics.admin.identity.issuer", () -> TestIdentityProvider.ISSUER);
        registry.add("openmetrics.admin.identity.audience", () -> STAFF_AUDIENCE);
        registry.add("openmetrics.admin.identity.jwk-set-uri", () -> IDP.url() + "/jwks");
    }

    @LocalServerPort
    private int publicPort;

    @Autowired
    private AdminServer server;

    @Autowired
    private JdbcTemplate jdbc;

    private final List<String> staffSubjects = new ArrayList<>();

    private String owner;

    private UUID ownerId;

    private UUID organization;

    private UUID site;

    private UUID otherSite;

    @BeforeEach
    void signUpOwnerWithTwoSites() throws IOException, InterruptedException {
        owner = signedUp("Ada Lovelace");
        ownerId = UUID.fromString(json(customer("GET", "/api/v1/me", owner, null)).get("id").asString());
        organization = UUID.fromString(json(customer("GET", "/api/v1/organizations", owner, null)).get("data").get(0)
                .get("id").asString());
        site = site("Shop");
        otherSite = site("Blog");
    }

    @AfterEach
    void deleteUsersAndTheirData() {
        final List<UUID> users = jdbc.queryForList("SELECT id FROM users WHERE idp_issuer = ?", UUID.class,
                TestIdentityProvider.ISSUER);
        for (final UUID user : users) {
            jdbc.update("""
                    DELETE FROM audit_log WHERE organization_id IN (SELECT organization_id FROM memberships
                                                                    WHERE user_id = ?)""", user);
            jdbc.update("""
                    DELETE FROM organizations WHERE id IN (SELECT organization_id FROM memberships WHERE user_id = ?)
                    """, user);
        }
        jdbc.update("DELETE FROM users WHERE idp_issuer = ?", TestIdentityProvider.ISSUER);
        jdbc.update("DELETE FROM admin_audit WHERE staff_subject = ANY (?)", (Object) staffSubjects.toArray(
                String[]::new));
    }

    @Nested
    class Grants {

        @Test
        void shouldLetAnOwnerGrantAccessToASiteAndRecordIt() throws Exception {
            // WHEN
            final HttpResponse<String> response = grant(owner, site, 48, "  Ticket 4711  ");

            // THEN
            assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
            final JsonNode grant = json(response);
            assertThat(grant.get("site_id").asString()).isEqualTo(site.toString());
            assertThat(grant.get("note").asString()).as("stripped").isEqualTo("Ticket 4711");
            assertThat(grant.get("in_force").asBoolean()).isTrue();
            assertThat(grant.get("views").asInt()).isZero();
            assertThat(grant.get("granted_by").asString()).isEqualTo(ownerId.toString());
            assertThat(jdbc.queryForObject("""
                    SELECT extract(epoch FROM expires_at - created_at)::int FROM support_grants WHERE id = ?::uuid
                    """, Integer.class, grant.get("id").asString())).as("48 hours").isEqualTo(48 * 3600);
            assertThat(audit("support_access.granted")).singleElement().isEqualTo("user " + ownerId);
        }

        @Test
        void shouldRefuseGrantsFromAdminsAndListThemOnlyForOwnersAndAdmins() throws Exception {
            // GIVEN
            final String admin = member("admin");
            final String viewer = member("viewer");
            grant(owner, null, 2, null);

            // WHEN
            final HttpResponse<String> byAdmin = grant(admin, site, 2, null);
            final HttpResponse<String> listedByAdmin = customer("GET", grants(), admin, null);
            final HttpResponse<String> listedByViewer = customer("GET", grants(), viewer, null);

            // THEN
            assertThat(byAdmin.statusCode()).as(byAdmin.body()).isEqualTo(403);
            assertThat(listedByAdmin.statusCode()).as(listedByAdmin.body()).isEqualTo(200);
            assertThat(json(listedByAdmin).get("data")).hasSize(1);
            assertThat(json(listedByAdmin).get("data").get(0).get("site_id").isNull()).as("every site").isTrue();
            assertThat(listedByViewer.statusCode()).as(listedByViewer.body()).isEqualTo(403);
        }

        @Test
        void shouldRefuseTooLongGrantsAndSitesOfOtherOrganizations() throws Exception {
            // GIVEN
            final UUID foreignOrganization = jdbc.queryForObject(
                    "INSERT INTO organizations (name) VALUES ('Other') RETURNING id", UUID.class);
            final UUID foreignSite = jdbc.queryForObject("INSERT INTO sites (organization_id, name, timezone) "
                    + "VALUES (?, 'Theirs', 'UTC') RETURNING id", UUID.class, foreignOrganization);

            // WHEN
            final HttpResponse<String> tooLong = grant(owner, site, 169, null);
            final HttpResponse<String> foreign = grant(owner, foreignSite, 2, null);

            // THEN
            jdbc.update("DELETE FROM organizations WHERE id = ?", foreignOrganization);
            assertThat(tooLong.statusCode()).as(tooLong.body()).isEqualTo(422);
            assertThat(foreign.statusCode()).as(foreign.body()).isEqualTo(422);
            assertThat(json(foreign).get("errors").get(0).get("pointer").asString()).isEqualTo("/site_id");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM support_grants WHERE organization_id = ?",
                    Integer.class, organization)).isZero();
        }

        @Test
        void shouldRevokeAGrantOnceAndKeepItListed() throws Exception {
            // GIVEN
            final String id = json(grant(owner, site, 24, null)).get("id").asString();

            // WHEN
            final HttpResponse<String> revoked = customer("POST", grants() + "/" + id + "/revoke", owner, null);
            final HttpResponse<String> again = customer("POST", grants() + "/" + id + "/revoke", owner, null);

            // THEN
            assertThat(revoked.statusCode()).as(revoked.body()).isEqualTo(200);
            assertThat(json(revoked).get("in_force").asBoolean()).isFalse();
            assertThat(json(revoked).get("revoked_at").isNull()).isFalse();
            assertThat(again.statusCode()).as(again.body()).isEqualTo(200);
            assertThat(json(again).get("revoked_at").asString()).as("unchanged")
                    .isEqualTo(json(revoked).get("revoked_at").asString());
            assertThat(audit("support_access.revoked")).as("recorded once").hasSize(1);
            assertThat(json(customer("GET", grants(), owner, null)).get("data")).hasSize(1);
        }

        @Test
        void shouldNotFindTheGrantOfAnotherOrganization() throws Exception {
            // GIVEN
            final String id = json(grant(owner, site, 24, null)).get("id").asString();
            final String stranger = signedUp("Mallory");

            // WHEN
            final HttpResponse<String> response = customer("POST", grants() + "/" + id + "/revoke", stranger, null);

            // THEN
            assertThat(response.statusCode()).as(response.body()).isEqualTo(404);
            assertThat(jdbc.queryForObject("SELECT revoked_at IS NULL FROM support_grants WHERE id = ?::uuid",
                    Boolean.class, id)).isTrue();
        }
    }

    @Nested
    class StaffViews {

        @Test
        void shouldRefuseAnalyticsWithoutAGrantAndRecordNothingForTheCustomer() throws Exception {
            // GIVEN
            final String subject = subject();

            // WHEN
            final HttpResponse<String> response = staff("GET", overview(site), staffToken(subject, "admin"), null);

            // THEN
            assertThat(response.statusCode()).as(response.body()).isEqualTo(403);
            assertThat(json(response).get("code").asString()).isEqualTo("support_access_required");
            assertThat(response.body()).doesNotContain("visitors");
            assertThat(audit("support_access.viewed")).isEmpty();
            assertThat(jdbc.queryForList("SELECT status FROM admin_audit WHERE staff_subject = ?", Integer.class,
                    subject)).containsExactly(403);
        }

        @Test
        void shouldServeAnalyticsWhileAGrantCoversTheSiteAndRecordEveryView() throws Exception {
            // GIVEN
            final String grantId = json(grant(owner, site, 24, "Ticket 4711")).get("id").asString();
            final String subject = subject();
            final String token = staffToken(subject, "support");

            // WHEN
            final HttpResponse<String> first = staff("GET", overview(site) + "?range=7d", token, null);
            final HttpResponse<String> second = staff("GET", overview(site), token, null);

            // THEN
            assertThat(first.statusCode()).as(first.body()).isEqualTo(200);
            final JsonNode body = json(first);
            assertThat(body.get("grant_id").asString()).isEqualTo(grantId);
            assertThat(body.get("visitors").asLong()).isZero();
            assertThat(body.get("breakdowns").valueStream().map(breakdown -> breakdown.get("dimension").asString()))
                    .containsExactly("channel", "source", "page", "country", "device");
            assertThat(second.statusCode()).as(second.body()).isEqualTo(200);
            final List<String> views = audit("support_access.viewed");
            assertThat(views).as("one record per view, by the same staff member").hasSize(2).containsOnly(
                    "staff " + UUID.nameUUIDFromBytes(("staff:" + subject).getBytes(StandardCharsets.UTF_8)));
            assertThat(jdbc.queryForList("""
                    SELECT details->>'view' FROM audit_log
                    WHERE organization_id = ? AND action = 'support_access.viewed' ORDER BY occurred_at
                    """, String.class, organization)).containsExactly("overview:7d", "overview:30d");
            final JsonNode listed = json(customer("GET", grants(), owner, null)).get("data").get(0);
            assertThat(listed.get("views").asInt()).isEqualTo(2);
            assertThat(listed.get("last_viewed_at").isNull()).isFalse();
            final JsonNode customerAudit = json(customer("GET", "/api/v1/organizations/" + organization
                    + "/audit-log?action=support_access", owner, null)).get("data");
            assertThat(customerAudit.valueStream().filter(record -> "staff".equals(record.get("actor").get("type")
                    .asString()))).as("the views in the customer's audit log").hasSize(2);
        }

        @Test
        void shouldRefuseSitesTheGrantDoesNotCoverAndEndedGrants() throws Exception {
            // GIVEN
            final String grantId = json(grant(owner, site, 24, null)).get("id").asString();
            final String token = staffToken(subject(), "support");

            // WHEN another site
            final HttpResponse<String> other = staff("GET", overview(otherSite), token, null);
            // WHEN revoked
            customer("POST", grants() + "/" + grantId + "/revoke", owner, null);
            final HttpResponse<String> revoked = staff("GET", overview(site), token, null);
            // WHEN expired
            jdbc.update("""
                    INSERT INTO support_grants (organization_id, site_id, granted_by, created_at, expires_at)
                    VALUES (?, NULL, ?, now() - interval '3 days', now() - interval '1 hour')
                    """, organization, ownerId);
            final HttpResponse<String> expired = staff("GET", overview(site), token, null);

            // THEN
            assertThat(other.statusCode()).as(other.body()).isEqualTo(403);
            assertThat(revoked.statusCode()).as(revoked.body()).isEqualTo(403);
            assertThat(expired.statusCode()).as(expired.body()).isEqualTo(403);
            assertThat(audit("support_access.viewed")).isEmpty();
        }

        @Test
        void shouldCoverEverySiteWithAGrantOfTheWholeOrganizationAndShowItInTheAccount() throws Exception {
            // GIVEN
            grant(owner, null, 1, null);
            final String token = staffToken(subject(), "support");

            // WHEN
            final HttpResponse<String> response = staff("GET", overview(otherSite), token, null);
            final JsonNode account = json(staff("GET", "/internal/admin/v1/organizations/" + organization, token,
                    null));

            // THEN
            assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
            assertThat(account.get("support_grants")).hasSize(1);
            assertThat(account.get("support_grants").get(0).get("site_id").isNull()).isTrue();
            assertThat(account.get("suspensions")).isEmpty();
        }

        @Test
        void shouldNotFindASiteOfAnotherOrganization() throws Exception {
            // GIVEN
            grant(owner, null, 1, null);
            final UUID foreignOrganization = jdbc.queryForObject(
                    "INSERT INTO organizations (name) VALUES ('Other') RETURNING id", UUID.class);
            final UUID foreignSite = jdbc.queryForObject("INSERT INTO sites (organization_id, name, timezone) "
                    + "VALUES (?, 'Theirs', 'UTC') RETURNING id", UUID.class, foreignOrganization);

            // WHEN the grant of this organization is used for a site of another
            final HttpResponse<String> response = staff("GET", overview(foreignSite), staffToken(subject(), "admin"),
                    null);

            // THEN
            jdbc.update("DELETE FROM organizations WHERE id = ?", foreignOrganization);
            assertThat(response.statusCode()).as(response.body()).isEqualTo(404);
        }
    }

    @Nested
    class SuspensionsByStaff {

        @Test
        void shouldSuspendASiteNotifyTheOwnersAndRecordIt() throws Exception {
            // GIVEN
            final String subject = subject();

            // WHEN
            final HttpResponse<String> response = suspend(staffToken(subject, "admin"), site);

            // THEN
            assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
            final JsonNode suspension = json(response);
            assertThat(suspension.get("active").asBoolean()).isTrue();
            assertThat(suspension.get("created_by").asString()).isEqualTo(subject + "@staff.test");
            assertThat(jdbc.queryForList("SELECT kind || ' ' || body FROM notifications WHERE user_id = ?",
                    String.class, ownerId)).containsExactly("suspension Your site sends spam. Reply to support.");
            assertThat(audit("suspension.started")).singleElement().asString().startsWith("staff ");
            final JsonNode listed = json(customer("GET", "/api/v1/organizations/" + organization + "/suspensions",
                    member("viewer"), null)).get("data");
            assertThat(listed).hasSize(1);
            assertThat(listed.get(0).get("notice").asString()).isEqualTo("Your site sends spam. Reply to support.");
            assertThat(listed.get(0).has("reason")).as("the reason is for staff only").isFalse();
        }

        @Test
        void shouldRefuseASecondSuspensionOfTheSameScopeAndSupportStaff() throws Exception {
            // GIVEN
            suspend(staffToken(subject(), "admin"), site);

            // WHEN
            final HttpResponse<String> again = suspend(staffToken(subject(), "admin"), site);
            final HttpResponse<String> bySupport = suspend(staffToken(subject(), "support"), otherSite);
            final HttpResponse<String> organizationWide = suspend(staffToken(subject(), "admin"), null);

            // THEN
            assertThat(again.statusCode()).as(again.body()).isEqualTo(409);
            assertThat(bySupport.statusCode()).as(bySupport.body()).isEqualTo(403);
            assertThat(organizationWide.statusCode()).as("another scope").isEqualTo(201);
        }

        @Test
        void shouldLiftASuspensionOnceAndNotifyTheOwners() throws Exception {
            // GIVEN
            final String token = staffToken(subject(), "admin");
            final String id = json(suspend(token, site)).get("id").asString();
            final String reason = "{\"reason\":\"Spam source removed\"}";

            // WHEN
            final HttpResponse<String> lifted = staff("POST", "/internal/admin/v1/suspensions/" + id + "/lift", token,
                    reason);
            final HttpResponse<String> again = staff("POST", "/internal/admin/v1/suspensions/" + id + "/lift", token,
                    reason);

            // THEN
            assertThat(lifted.statusCode()).as(lifted.body()).isEqualTo(200);
            assertThat(json(lifted).get("active").asBoolean()).isFalse();
            assertThat(json(lifted).get("lift_reason").asString()).isEqualTo("Spam source removed");
            assertThat(again.statusCode()).as(again.body()).isEqualTo(409);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM notifications WHERE user_id = ?", Integer.class,
                    ownerId)).as("suspended and resumed").isEqualTo(2);
            assertThat(audit("suspension.lifted")).hasSize(1);
        }

        @Test
        void shouldRefuseSitesAndFlagsOfOtherOrganizations() throws Exception {
            // GIVEN
            final UUID foreignOrganization = jdbc.queryForObject(
                    "INSERT INTO organizations (name) VALUES ('Other') RETURNING id", UUID.class);
            final UUID foreignSite = jdbc.queryForObject("INSERT INTO sites (organization_id, name, timezone) "
                    + "VALUES (?, 'Theirs', 'UTC') RETURNING id", UUID.class, foreignOrganization);
            final UUID foreignFlag = jdbc.queryForObject("""
                    INSERT INTO abuse_flags (organization_id, category, note, created_by)
                    VALUES (?, 'spam', 'Spam', 'grace@staff.test') RETURNING id
                    """, UUID.class, foreignOrganization);
            final String token = staffToken(subject(), "admin");

            // WHEN
            final HttpResponse<String> site = suspend(token, foreignSite);
            final HttpResponse<String> flag = staff("POST", suspensions(), token, """
                    {"site_id": null, "reason": "Spam traffic", "notice": "Your sites send spam.",
                     "abuse_flag_id": "%s"}""".formatted(foreignFlag));

            // THEN
            jdbc.update("DELETE FROM organizations WHERE id = ?", foreignOrganization);
            assertThat(site.statusCode()).as(site.body()).isEqualTo(422);
            assertThat(json(site).get("errors").get(0).get("pointer").asString()).isEqualTo("/site_id");
            assertThat(flag.statusCode()).as(flag.body()).isEqualTo(422);
            assertThat(json(flag).get("errors").get(0).get("pointer").asString()).isEqualTo("/abuse_flag_id");
        }
    }

    private HttpResponse<String> grant(final String token, final @Nullable UUID siteId, final int hours,
            final @Nullable String note) throws IOException, InterruptedException {
        final Map<String, @Nullable Object> body = new LinkedHashMap<>();
        body.put("site_id", siteId == null ? null : siteId.toString());
        body.put("hours", hours);
        body.put("note", note);
        return customer("POST", grants(), token, JSON.writeValueAsString(body));
    }

    private HttpResponse<String> suspend(final String token, final @Nullable UUID siteId)
            throws IOException, InterruptedException {
        return staff("POST", suspensions(), token, """
                {"site_id": %s, "reason": "Spam traffic, ticket 4712", "notice": "Your site sends spam. Reply to support."}
                """.formatted(siteId == null ? "null" : "\"" + siteId + "\""));
    }

    private String grants() {
        return "/api/v1/organizations/" + organization + "/support-access";
    }

    private String suspensions() {
        return "/internal/admin/v1/organizations/" + organization + "/suspensions";
    }

    private String overview(final UUID siteId) {
        return "/internal/admin/v1/organizations/" + organization + "/sites/" + siteId + "/overview";
    }

    /** The actors of the organization's audit records of an action, as "type id", oldest first. */
    private List<String> audit(final String action) {
        return jdbc.queryForList("""
                SELECT actor_type || ' ' || actor_id FROM audit_log WHERE organization_id = ? AND action = ?
                ORDER BY occurred_at
                """, String.class, organization, action);
    }

    private UUID site(final String name) {
        return jdbc.queryForObject("INSERT INTO sites (organization_id, name, timezone) VALUES (?, ?, 'Europe/Berlin') "
                + "RETURNING id", UUID.class, organization, name);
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
        final UUID user = UUID.fromString(json(customer("GET", "/api/v1/me", token, null)).get("id").asString());
        jdbc.update("INSERT INTO memberships (organization_id, user_id, role) VALUES (?, ?, ?)", organization, user,
                role);
        return token;
    }

    private String subject() {
        final String subject = "staff-" + UUID.randomUUID();
        staffSubjects.add(subject);
        return subject;
    }

    private static String staffToken(final String subject, final String role) {
        return IDP.token(subject, List.of(STAFF_AUDIENCE), Map.of("amr", List.of("pwd", "otp"),
                ROLES, Map.of(role, Map.of("1", "staff.test")), "email", subject + "@staff.test"));
    }

    private HttpResponse<String> customer(final String method, final String path, final String token,
            final @Nullable String body) throws IOException, InterruptedException {
        return send(publicPort, method, path, token, body);
    }

    private HttpResponse<String> staff(final String method, final String path, final String token,
            final @Nullable String body) throws IOException, InterruptedException {
        return send(server.port(), method, path, token, body);
    }

    private static HttpResponse<String> send(final int port, final String method, final String path,
            final String token, final @Nullable String body) throws IOException, InterruptedException {
        final HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + token)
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
}
