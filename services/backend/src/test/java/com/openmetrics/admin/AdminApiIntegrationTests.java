package com.openmetrics.admin;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.identity.TestIdentityProvider;
import com.openmetrics.plans.Allowance;
import com.openmetrics.plans.Entitlements;
import com.openmetrics.plans.Feature;
import com.openmetrics.plans.TestPlans;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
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
 * The Admin API on its own port (contracts/admin-openapi.yaml): the port separation, staff tokens with a second factor
 * and roles, the lookup, overrides, abuse flags and the audit of every call.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class AdminApiIntegrationTests extends AbstractIntegrationTest {

    private static final TestIdentityProvider IDP = new TestIdentityProvider();

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final String STAFF_AUDIENCE = "staff-project";

    private static final String ROLES = "urn:zitadel:iam:org:project:roles";

    /** Far above what one test sends with one staff member, except the rate limit test. */
    private static final int RATE_LIMIT = 20;

    @DynamicPropertySource
    static void identityProviders(final DynamicPropertyRegistry registry) {
        registry.add("openmetrics.identity.issuer", () -> TestIdentityProvider.ISSUER);
        registry.add("openmetrics.identity.audience", () -> TestIdentityProvider.AUDIENCE);
        registry.add("openmetrics.identity.jwk-set-uri", () -> IDP.url() + "/jwks");
        registry.add("openmetrics.identity.userinfo-uri", () -> IDP.url() + "/userinfo");
        registry.add("openmetrics.admin.identity.issuer", () -> TestIdentityProvider.ISSUER);
        registry.add("openmetrics.admin.identity.audience", () -> STAFF_AUDIENCE);
        registry.add("openmetrics.admin.identity.jwk-set-uri", () -> IDP.url() + "/jwks");
        registry.add("openmetrics.admin.rate-limit-per-minute", () -> RATE_LIMIT);
    }

    @LocalServerPort
    private int publicPort;

    @Autowired
    private AdminServer server;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private Entitlements entitlements;

    @Autowired
    private AdminAuditCleanup cleanup;

    private final List<String> subjects = new ArrayList<>();

    private UUID organization;

    private String marker;

    @BeforeEach
    void createOrganization() {
        marker = "admin" + UUID.randomUUID().toString().substring(0, 8);
        organization = jdbc.queryForObject("INSERT INTO organizations (name) VALUES (?) RETURNING id", UUID.class,
                "Acme " + marker);
        final UUID user = jdbc.queryForObject("""
                INSERT INTO users (idp_issuer, idp_subject, email, display_name) VALUES ('https://other.test', ?, ?, ?)
                RETURNING id
                """, UUID.class, marker, marker + "@acme.example", "Jane Doe");
        jdbc.update("INSERT INTO memberships (organization_id, user_id, role) VALUES (?, ?, 'owner')", organization,
                user);
        final UUID site = jdbc.queryForObject("""
                INSERT INTO sites (organization_id, name, timezone) VALUES (?, 'Shop', 'Europe/Berlin') RETURNING id
                """, UUID.class, organization);
        jdbc.update("INSERT INTO site_hostnames (site_id, organization_id, hostname) VALUES (?, ?, ?)", site,
                organization, marker + ".acme.example");
    }

    @AfterEach
    void deleteOrganization() {
        jdbc.update("DELETE FROM organizations WHERE id = ?", organization);
        jdbc.update("DELETE FROM users WHERE idp_subject = ?", marker);
        jdbc.update("DELETE FROM admin_audit WHERE staff_subject = ANY (?) OR path LIKE ?",
                subjects.toArray(String[]::new), "%" + organization + "%");
    }

    @Nested
    class Network {

        @Test
        void shouldNotServeTheAdminApiOnThePublicPort() throws Exception {
            // WHEN
            final HttpResponse<String> response = send(publicPort, "GET", "/internal/admin/v1/me", admin(), null);

            // THEN
            assertThat(response.statusCode()).as("status").isEqualTo(404);
            assertThat(json(response).get("code").asString()).as("code").isEqualTo("unknown_endpoint");
        }

        @Test
        void shouldNotServeTheCustomerApiOnTheAdminPort() throws Exception {
            // WHEN
            final HttpResponse<String> response = send(server.port(), "GET", "/api/v1/me",
                    IDP.token("user-" + UUID.randomUUID()), null);

            // THEN
            assertThat(response.statusCode()).as("status").isEqualTo(404);
            assertThat(json(response).get("code").asString()).as("code").isEqualTo("unknown_endpoint");
        }

        @Test
        void shouldServeTheHealthEndpointOnTheAdminPort() throws Exception {
            // WHEN
            final HttpResponse<String> response = send(server.port(), "GET", "/actuator/health", null, null);

            // THEN
            assertThat(response.statusCode()).as("status").isEqualTo(200);
        }
    }

    @Nested
    class Access {

        @Test
        void shouldRefuseAndAuditACallWithoutAToken() throws Exception {
            // WHEN
            final HttpResponse<String> response = admin("GET", "/internal/admin/v1/organizations/" + organization,
                    null, null);

            // THEN
            assertThat(response.statusCode()).as("status").isEqualTo(401);
            assertThat(json(response).get("code").asString()).as("code").isEqualTo("unauthenticated");
            assertThat(auditStatuses(null)).as("audited without a staff member").contains(401);
        }

        @Test
        void shouldRefuseACustomerToken() throws Exception {
            // GIVEN: a valid token of the customer API
            final String customer = IDP.token("user-" + UUID.randomUUID());

            // WHEN
            final HttpResponse<String> response = admin("GET", "/internal/admin/v1/organizations/" + organization,
                    customer, null);

            // THEN
            assertThat(response.statusCode()).as("status").isEqualTo(401);
            assertThat(auditStatuses(null)).as("audited without a staff member").contains(401);
        }

        @Test
        void shouldRefuseAStaffTokenWithoutASecondFactor() throws Exception {
            // GIVEN
            final String subject = subject();
            final String token = IDP.token(subject, List.of(STAFF_AUDIENCE),
                    Map.of("amr", List.of("pwd"), ROLES, Map.of("admin", Map.of("1", "staff")),
                            "email", subject + "@staff.test"));

            // WHEN
            final HttpResponse<String> response = admin("GET", "/internal/admin/v1/me", token, null);

            // THEN
            assertThat(response.statusCode()).as("status").isEqualTo(403);
            assertThat(json(response).get("code").asString()).as("code").isEqualTo("mfa_required");
            assertThat(auditStatuses(subject)).as("audited").containsExactly(403);
        }

        @Test
        void shouldRefuseAStaffTokenWithoutAStaffRole() throws Exception {
            // GIVEN
            final String subject = subject();
            final String token = IDP.token(subject, List.of(STAFF_AUDIENCE),
                    Map.of("amr", List.of("pwd", "otp"), ROLES, Map.of("customer", Map.of())));

            // WHEN
            final HttpResponse<String> response = admin("GET", "/internal/admin/v1/me", token, null);

            // THEN
            assertThat(response.statusCode()).as("status").isEqualTo(403);
            assertThat(json(response).get("code").asString()).as("code").isEqualTo("forbidden");
        }

        @Test
        void shouldRefuseAnIdTokenOfTheStaffProvider() throws Exception {
            // GIVEN: a token with an ID token's claim
            final String token = IDP.token(subject(), List.of(STAFF_AUDIENCE),
                    Map.of("amr", List.of("otp"), ROLES, List.of("admin"), "nonce", "n-0S6_WzA2Mj"));

            // WHEN
            final HttpResponse<String> response = admin("GET", "/internal/admin/v1/me", token, null);

            // THEN
            assertThat(response.statusCode()).as("status").isEqualTo(401);
        }

        @Test
        void shouldReadTheStaffMemberWithTheirRoles() throws Exception {
            // GIVEN: roles as a list
            final String subject = subject();
            final String token = IDP.token(subject, List.of(STAFF_AUDIENCE), Map.of("amr", List.of("pwd", "u2f"),
                    ROLES, List.of("support"), "email", "ada@staff.test", "name", "Ada"));

            // WHEN
            final JsonNode me = json(admin("GET", "/internal/admin/v1/me", token, null));

            // THEN
            assertThat(me.get("subject").asString()).as("subject").isEqualTo(subject);
            assertThat(me.get("email").asString()).as("email").isEqualTo("ada@staff.test");
            assertThat(me.get("name").asString()).as("name").isEqualTo("Ada");
            assertThat(me.get("roles").toString()).as("roles").isEqualTo("[\"support\"]");
        }

        @Test
        void shouldKeepTheAdminOperationsFromSupport() throws Exception {
            // GIVEN
            final String support = support();

            // WHEN
            final HttpResponse<String> override = admin("POST", overrides(), support,
                    "{\"feature\":\"events\",\"quantity\":5,\"ends_on\":\"" + today().plusDays(3)
                            + "\",\"reason\":\"Ticket 1\"}");
            final HttpResponse<String> audit = admin("GET", "/internal/admin/v1/audit", support, null);

            // THEN
            assertThat(override.statusCode()).as("override status").isEqualTo(403);
            assertThat(json(override).get("code").asString()).as("override code").isEqualTo("forbidden");
            assertThat(audit.statusCode()).as("audit status").isEqualTo(403);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM plan_overrides WHERE organization_id = ?",
                    Integer.class, organization)).as("overrides").isZero();
        }
    }

    @Nested
    class Lookup {

        @Test
        void shouldFindAnOrganizationByNameEmailHostnameAndId() throws Exception {
            // GIVEN
            final String support = support();

            // WHEN / THEN
            for (final String query : List.of(marker.toUpperCase(Locale.ROOT), marker + "@ACME.example",
                    marker + ".acme.example", organization.toString())) {
                final JsonNode found = json(admin("GET", "/internal/admin/v1/organizations?q=" + query, support,
                        null)).get("data");
                assertThat(found).as("found by %s", query).hasSize(1);
                assertThat(found.get(0).get("id").asString()).as("organization").isEqualTo(organization.toString());
                assertThat(found.get(0).get("members").asInt()).as("members").isEqualTo(1);
                assertThat(found.get(0).get("sites").asInt()).as("sites").isEqualTo(1);
                assertThat(found.get(0).get("plan").get("id").asString()).as("plan").isEqualTo("early_access");
            }
            assertThat(jdbc.queryForList("""
                    SELECT target_id FROM admin_audit WHERE staff_subject = ? AND action = 'organization.searched'
                    """, String.class, subjects.getLast())).as("audited searches").hasSize(4)
                    .contains(organization.toString());
        }

        @Test
        void shouldNotMatchAPartOfAnEmailOrAWildcard() throws Exception {
            // WHEN
            final JsonNode partOfEmail = json(admin("GET", "/internal/admin/v1/organizations?q=" + marker
                    + "@acme", support(), null)).get("data");
            final JsonNode wildcard = json(admin("GET", "/internal/admin/v1/organizations?q=%25%25", support(),
                    null)).get("data");

            // THEN
            assertThat(partOfEmail).as("part of an email").isEmpty();
            assertThat(wildcard.toString()).as("a wildcard").doesNotContain(organization.toString());
        }

        @Test
        void shouldShowTheAccountMetadata() throws Exception {
            // GIVEN
            jdbc.update("""
                    INSERT INTO organization_quotas (organization_id, scope, period_starts_on, period_ends_on, state,
                                                     events, allowance)
                    VALUES (?, 'production', DATE '2026-12-01', DATE '2026-12-31', 'soft', 900, 1000)
                    """, organization);

            // WHEN
            final HttpResponse<String> response = admin("GET", "/internal/admin/v1/organizations/" + organization,
                    support(), null);

            // THEN
            assertThat(response.statusCode()).as("status").isEqualTo(200);
            final JsonNode detail = json(response);
            assertThat(detail.get("name").asString()).as("name").isEqualTo("Acme " + marker);
            assertThat(detail.get("members").get(0).get("email").asString()).as("member")
                    .isEqualTo(marker + "@acme.example");
            assertThat(detail.get("members").get(0).get("role").asString()).as("role").isEqualTo("owner");
            assertThat(detail.get("sites").get(0).get("hostnames").get(0).asString()).as("hostname")
                    .isEqualTo(marker + ".acme.example");
            assertThat(detail.get("plan").get("id").asString()).as("plan").isEqualTo("early_access");
            assertThat(detail.get("plan").get("overridden").asBoolean()).as("overridden").isFalse();
            assertThat(detail.get("quotas").get(0).get("state").asString()).as("quota").isEqualTo("soft");
            assertThat(detail.get("quotas").get(0).get("allowance").asLong()).as("allowance").isEqualTo(1000);
            assertThat(detail.get("overrides")).as("overrides").isEmpty();
            assertThat(detail.get("abuse_flags")).as("flags").isEmpty();
            assertThat(detail.toString()).as("no analytics").doesNotContain("visitors").doesNotContain("pageviews");
            assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM admin_audit
                    WHERE staff_subject = ? AND action = 'organization.viewed' AND target_id = ? AND status = 200
                    """, Integer.class, subjects.getLast(), organization.toString())).as("audited").isEqualTo(1);
        }

        @Test
        void shouldAnswerNotFoundForAnUnknownOrganization() throws Exception {
            // WHEN
            final HttpResponse<String> response = admin("GET", "/internal/admin/v1/organizations/" + UUID.randomUUID(),
                    support(), null);

            // THEN
            assertThat(response.statusCode()).as("status").isEqualTo(404);
            assertThat(json(response).get("code").asString()).as("code").isEqualTo("not_found");
        }

        @Test
        void shouldListThePlans() throws Exception {
            // WHEN
            final JsonNode plans = json(admin("GET", "/internal/admin/v1/plans", support(), null)).get("data");

            // THEN
            assertThat(plans.toString()).as("plans").contains("\"id\":\"early_access\"");
            for (final JsonNode plan : plans) {
                if ("early_access".equals(plan.get("id").asString())) {
                    assertThat(plan.get("default").asBoolean()).as("default").isTrue();
                }
            }
        }
    }

    @Nested
    class Overrides {

        @Test
        void shouldGiveALimitAndRevokeIt() throws Exception {
            // GIVEN
            new TestPlans(jdbc).onPlan(organization, Map.of(Feature.EVENTS, 100L));
            final String admin = admin();

            // WHEN
            final HttpResponse<String> created = admin("POST", overrides(), admin,
                    "{\"feature\":\"events\",\"quantity\":5000,\"ends_on\":\"" + today().plusDays(30)
                            + "\",\"reason\":\"  Launch week, ticket 4711  \"}");

            // THEN
            assertThat(created.statusCode()).as("status").isEqualTo(201);
            final JsonNode override = json(created);
            assertThat(override.get("active").asBoolean()).as("active").isTrue();
            assertThat(override.get("starts_on").asString()).as("starts on").isEqualTo(today().toString());
            assertThat(override.get("reason").asString()).as("reason").isEqualTo("Launch week, ticket 4711");
            assertThat(override.get("created_by").asString()).as("created by").endsWith("@staff.test");
            assertThat(entitlements.allowance(organization, Feature.EVENTS)).as("events")
                    .isEqualTo(Allowance.of(5000));
            final JsonNode plan = json(admin("GET", "/internal/admin/v1/organizations/" + organization, admin, null))
                    .get("plan");
            assertThat(plan.get("overridden").asBoolean()).as("overridden").isTrue();
            assertThat(plan.get("entitlements").get(0).get("quantity").asLong()).as("events").isEqualTo(5000);
            assertThat(jdbc.queryForObject("""
                    SELECT reason FROM admin_audit WHERE staff_subject = ? AND action = 'plan_override.created'
                      AND status = 201
                    """, String.class, subjects.getLast())).as("audited reason").isEqualTo("Launch week, ticket 4711");

            // WHEN revoked
            final String id = override.get("id").asString();
            final JsonNode revoked = json(admin("POST", overrides() + "/" + id + "/revoke", admin,
                    "{\"reason\":\"Launch is over\"}"));

            // THEN
            assertThat(revoked.get("active").asBoolean()).as("active").isFalse();
            assertThat(revoked.get("ends_on").asString()).as("ends on").isEqualTo(today().toString());
            assertThat(revoked.get("revoked_by").asString()).as("revoked by").endsWith("@staff.test");
            assertThat(entitlements.allowance(organization, Feature.EVENTS)).as("events").isEqualTo(Allowance.of(100));
            assertThat(json(admin("POST", overrides() + "/" + id + "/revoke", admin, "{\"reason\":\"Again\"}"))
                    .get("revoked_at").asString()).as("revoked once").isEqualTo(revoked.get("revoked_at").asString());
        }

        @Test
        void shouldPutTheOrganizationOnAnotherPlan() throws Exception {
            // GIVEN
            final String large = new TestPlans(jdbc).plan(Map.of(Feature.EVENTS, 9000L));

            // WHEN
            final HttpResponse<String> created = admin("POST", overrides(), admin(),
                    "{\"plan_id\":\"" + large + "\",\"ends_on\":\"" + today().plusDays(1) + "\",\"reason\":\"Trial\"}");

            // THEN
            assertThat(created.statusCode()).as("status").isEqualTo(201);
            assertThat(entitlements.currentPlan(organization).id()).as("plan").isEqualTo(large);
            assertThat(entitlements.subscriptionPlan(organization).id()).as("subscription").isEqualTo("early_access");
        }

        @Test
        void shouldRefuseAnInvalidOverride() throws Exception {
            // GIVEN
            final String admin = admin();
            final String endsOn = today().plusDays(5).toString();

            // WHEN / THEN
            for (final String body : List.of(
                    "{\"ends_on\":\"" + endsOn + "\",\"reason\":\"Neither\"}",
                    "{\"plan_id\":\"early_access\",\"feature\":\"events\",\"ends_on\":\"" + endsOn
                            + "\",\"reason\":\"Both\"}",
                    "{\"plan_id\":\"no_such_plan\",\"ends_on\":\"" + endsOn + "\",\"reason\":\"Unknown\"}",
                    "{\"plan_id\":\"early_access\",\"quantity\":3,\"ends_on\":\"" + endsOn + "\",\"reason\":\"Qty\"}",
                    "{\"feature\":\"teleportation\",\"ends_on\":\"" + endsOn + "\",\"reason\":\"Feature\"}",
                    "{\"feature\":\"events\",\"ends_on\":\"" + today() + "\",\"reason\":\"Today\"}",
                    "{\"feature\":\"events\",\"ends_on\":\"" + today().plusDays(367) + "\",\"reason\":\"Far\"}",
                    "{\"feature\":\"events\",\"ends_on\":\"" + endsOn + "\",\"reason\":\"   \"}")) {
                final HttpResponse<String> response = admin("POST", overrides(), admin, body);
                assertThat(response.statusCode()).as("status of %s", body).isEqualTo(422);
                assertThat(json(response).get("code").asString()).as("code of %s", body)
                        .isEqualTo("validation_failed");
            }
            assertThat(jdbc.queryForObject("SELECT count(*) FROM plan_overrides WHERE organization_id = ?",
                    Integer.class, organization)).as("overrides").isZero();
        }

        @Test
        void shouldAnswerNotFoundForAnOverrideOfAnotherOrganization() throws Exception {
            // WHEN
            final HttpResponse<String> response = admin("POST", overrides() + "/" + UUID.randomUUID() + "/revoke",
                    admin(), "{\"reason\":\"Not here\"}");

            // THEN
            assertThat(response.statusCode()).as("status").isEqualTo(404);
        }
    }

    @Nested
    class AbuseFlags {

        @Test
        void shouldFlagAndResolve() throws Exception {
            // GIVEN
            final String support = support();
            final String admin = admin();

            // WHEN flagged by support
            final HttpResponse<String> created = admin("POST", flags(), support,
                    "{\"category\":\"spam\",\"note\":\"Referrer spam, ticket 4712\"}");

            // THEN
            assertThat(created.statusCode()).as("status").isEqualTo(201);
            final JsonNode flag = json(created);
            assertThat(flag.get("resolved_at").isNull()).as("open").isTrue();
            assertThat(json(admin("GET", "/internal/admin/v1/organizations?q=" + marker, support, null))
                    .get("data").get(0).get("open_abuse_flags").asInt()).as("open flags").isEqualTo(1);

            // WHEN resolved
            final String path = flags() + "/" + flag.get("id").asString() + "/resolve";
            final HttpResponse<String> bySupport = admin("POST", path, support, "{\"reason\":\"Cleared\"}");
            final JsonNode resolved = json(admin("POST", path, admin, "{\"reason\":\"Hostnames removed\"}"));
            final JsonNode again = json(admin("POST", path, admin, "{\"reason\":\"Again\"}"));

            // THEN
            assertThat(bySupport.statusCode()).as("support resolving").isEqualTo(403);
            assertThat(resolved.get("resolution").asString()).as("resolution").isEqualTo("Hostnames removed");
            assertThat(again.get("resolution").asString()).as("resolved once").isEqualTo("Hostnames removed");
            assertThat(jdbc.queryForObject("""
                    SELECT reason FROM admin_audit WHERE staff_subject = ? AND action = 'abuse_flag.created'
                    """, String.class, subjects.getFirst())).as("audited note").isEqualTo("Referrer spam, ticket 4712");
        }

        @Test
        void shouldRefuseAnUnknownCategory() throws Exception {
            // WHEN
            final HttpResponse<String> response = admin("POST", flags(), support(),
                    "{\"category\":\"weather\",\"note\":\"Rain\"}");

            // THEN
            assertThat(response.statusCode()).as("status").isBetween(400, 422);
        }
    }

    @Nested
    class AccountDeletions {

        private UUID user;

        @BeforeEach
        void findTheMember() {
            user = jdbc.queryForObject("SELECT id FROM users WHERE idp_subject = ?", UUID.class, marker);
        }

        @AfterEach
        void deleteTheRequests() {
            jdbc.update("DELETE FROM audit_log WHERE target_type = 'deletion_request' AND target_id IN "
                    + "(SELECT id FROM deletion_requests WHERE requested_by = ?)", user);
            jdbc.update("DELETE FROM deletion_requests WHERE requested_by = ?", user);
        }

        /** Blocks the member's account and records its deletion request, as {@code DELETE /api/v1/me} does. */
        private UUID requestAccountDeletion() {
            jdbc.update("UPDATE users SET disabled_at = now() WHERE id = ?", user);
            return jdbc.queryForObject("INSERT INTO deletion_requests (scope, requested_by) VALUES ('account', ?) "
                    + "RETURNING id", UUID.class, user);
        }

        private String cancel(final UUID request) {
            return "/internal/admin/v1/account-deletions/" + request + "/cancel";
        }

        @Test
        void shouldShowAPendingDeletionAndCancelIt() throws Exception {
            // GIVEN a member who asked to delete their account
            final UUID request = requestAccountDeletion();
            final JsonNode before = json(admin("GET", "/internal/admin/v1/organizations/" + organization, support(),
                    null)).get("members").get(0);
            assertThat(before.get("disabled").asBoolean()).as("disabled before").isTrue();
            assertThat(before.get("account_deletion").get("request_id").asString()).as("request")
                    .isEqualTo(request.toString());
            final Instant requestedAt = Instant.parse(before.get("account_deletion").get("requested_at").asString());
            assertThat(Instant.parse(before.get("account_deletion").get("cancellable_until").asString()))
                    .as("cancellable until the grace period ends").isEqualTo(requestedAt.plus(24, ChronoUnit.HOURS));

            // WHEN support cancels it
            final String token = support();
            final HttpResponse<String> response = admin("POST", cancel(request), token,
                    "{\"reason\":\"User asked to keep the account, ticket 4810\"}");

            // THEN the request is cancelled, the account unblocked, and both audits name the staff member
            assertThat(response.statusCode()).as("status (%s)", response.body()).isEqualTo(204);
            assertThat(jdbc.queryForObject("SELECT status FROM deletion_requests WHERE id = ?", String.class, request))
                    .as("request status").isEqualTo("cancelled");
            assertThat(jdbc.queryForObject("SELECT disabled_at IS NULL FROM users WHERE id = ?", Boolean.class, user))
                    .as("account unblocked").isTrue();
            assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM audit_log
                    WHERE actor_type = 'staff' AND action = 'deletion_request.status_changed' AND target_id = ?
                      AND details ->> 'to' = 'cancelled'
                    """, Integer.class, request)).as("customer audit record").isEqualTo(1);
            assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM admin_audit
                    WHERE staff_subject = ? AND action = 'account_deletion.cancelled' AND target_type = 'deletion_request'
                      AND target_id = ? AND reason = 'User asked to keep the account, ticket 4810' AND status = 204
                    """, Integer.class, subjects.getLast(), request.toString())).as("admin audit record").isEqualTo(1);
            final JsonNode after = json(admin("GET", "/internal/admin/v1/organizations/" + organization, support(),
                    null)).get("members").get(0);
            assertThat(after.get("disabled").asBoolean()).as("disabled after").isFalse();
            assertThat(after.get("account_deletion").isNull()).as("no deletion after").isTrue();
        }

        @Test
        void shouldRefuseToCancelTwiceOrAfterTheGracePeriod() throws Exception {
            // GIVEN one cancelled deletion and one the deletion job has already scheduled
            final UUID cancelled = requestAccountDeletion();
            assertThat(admin("POST", cancel(cancelled), support(), "{\"reason\":\"ticket 1\"}").statusCode())
                    .as("first cancel").isEqualTo(204);
            final UUID scheduled = requestAccountDeletion();
            jdbc.update("UPDATE deletion_requests SET status = 'scheduled' WHERE id = ?", scheduled);

            // WHEN / THEN both answer conflict, and the scheduled account stays blocked
            assertThat(admin("POST", cancel(cancelled), support(), "{\"reason\":\"ticket 2\"}").statusCode())
                    .as("second cancel").isEqualTo(409);
            final HttpResponse<String> late = admin("POST", cancel(scheduled), support(), "{\"reason\":\"ticket 3\"}");
            assertThat(late.statusCode()).as("late cancel").isEqualTo(409);
            assertThat(json(late).get("code").asString()).as("code").isEqualTo("conflict");
            assertThat(jdbc.queryForObject("SELECT status FROM deletion_requests WHERE id = ?", String.class,
                    scheduled)).as("scheduled request").isEqualTo("scheduled");
            assertThat(jdbc.queryForObject("SELECT disabled_at IS NULL FROM users WHERE id = ?", Boolean.class, user))
                    .as("account still blocked").isFalse();
        }

        @Test
        void shouldAnswerNotFoundForAnUnknownIdOrAnotherKindOfDeletion() throws Exception {
            // GIVEN the deletion of a site of the organization, which is not an account deletion
            final UUID data = jdbc.queryForObject("""
                    INSERT INTO deletion_requests (scope, requested_by, organization_id, site_id)
                    SELECT 'site', ?, organization_id, id FROM sites WHERE organization_id = ? RETURNING id
                    """, UUID.class, user, organization);

            // WHEN / THEN
            assertThat(admin("POST", cancel(UUID.randomUUID()), support(), "{\"reason\":\"ticket\"}").statusCode())
                    .as("unknown").isEqualTo(404);
            assertThat(admin("POST", cancel(data), support(), "{\"reason\":\"ticket\"}").statusCode())
                    .as("site deletion").isEqualTo(404);
            assertThat(jdbc.queryForObject("SELECT status FROM deletion_requests WHERE id = ?", String.class, data))
                    .as("site deletion untouched").isEqualTo("requested");
        }

        @Test
        void shouldAskForAReason() throws Exception {
            // GIVEN
            final UUID request = requestAccountDeletion();

            // WHEN
            final HttpResponse<String> response = admin("POST", cancel(request), support(), "{\"reason\":\" \"}");

            // THEN
            assertThat(response.statusCode()).as("status").isEqualTo(422);
            assertThat(jdbc.queryForObject("SELECT status FROM deletion_requests WHERE id = ?", String.class, request))
                    .as("request status").isEqualTo("requested");
        }
    }

    @Nested
    class RateLimits {

        @Test
        void shouldRefuseAndAuditAStaffMemberAboveTheLimitButNotOthers() throws Exception {
            // GIVEN: one staff member uses up the limit
            final String token = support();
            final String subject = subjects.getLast();
            for (int i = 0; i < RATE_LIMIT; i++) {
                assertThat(admin("GET", "/internal/admin/v1/me", token, null).statusCode()).as("call " + i)
                        .isEqualTo(200);
            }

            // WHEN
            final HttpResponse<String> refused = admin("GET", "/internal/admin/v1/me", token, null);
            final HttpResponse<String> other = admin("GET", "/internal/admin/v1/me", support(), null);

            // THEN
            assertThat(refused.statusCode()).as("status").isEqualTo(429);
            assertThat(json(refused).get("code").asString()).as("code").isEqualTo("rate_limited");
            assertThat(refused.headers().firstValue("Retry-After").map(Integer::parseInt)).as("Retry-After")
                    .hasValueSatisfying(seconds -> assertThat(seconds).isBetween(1, 60));
            assertThat(other.statusCode()).as("another staff member").isEqualTo(200);
            assertThat(auditStatuses(subject)).as("audited").hasSize(RATE_LIMIT + 1).containsOnlyOnce(429);
        }
    }

    @Nested
    class Audit {

        @Test
        void shouldListTheCallsOfATarget() throws Exception {
            // GIVEN
            final String admin = admin();
            admin("GET", "/internal/admin/v1/organizations/" + organization, admin, null);
            admin("POST", flags(), admin, "{\"category\":\"other\",\"note\":\"Odd signups\"}");

            // WHEN
            final JsonNode entries = json(admin("GET", "/internal/admin/v1/audit?target_type=organization&target_id="
                    + organization, admin, null)).get("data");

            // THEN: newest first
            assertThat(entries).as("entries").hasSize(2);
            assertThat(entries.get(0).get("action").asString()).as("newest").isEqualTo("abuse_flag.created");
            assertThat(entries.get(0).get("reason").asString()).as("reason").isEqualTo("Odd signups");
            assertThat(entries.get(0).get("status").asInt()).as("status").isEqualTo(201);
            assertThat(entries.get(1).get("action").asString()).as("oldest").isEqualTo("organization.viewed");
        }

        @Test
        void shouldRefuseAnUnknownTargetType() throws Exception {
            // WHEN
            final HttpResponse<String> response = admin("GET", "/internal/admin/v1/audit?target_type=planet",
                    admin(), null);

            // THEN
            assertThat(response.statusCode()).as("status").isEqualTo(422);
        }

        @Test
        void shouldDeleteRowsOlderThanTheRetention() {
            // GIVEN
            final String subject = subject();
            jdbc.update("""
                    INSERT INTO admin_audit (at, staff_subject, method, path, status) VALUES (?, ?, 'GET', '/old', 200),
                                                                                       (now(), ?, 'GET', '/new', 200)
                    """, Timestamp.from(Instant.now().minus(401, ChronoUnit.DAYS)), subject, subject);

            // WHEN
            final int deleted = cleanup.deleteOld();

            // THEN
            assertThat(deleted).as("deleted").isPositive();
            assertThat(jdbc.queryForList("SELECT path FROM admin_audit WHERE staff_subject = ?", String.class,
                    subject)).as("kept").containsExactly("/new");
        }
    }

    private String overrides() {
        return "/internal/admin/v1/organizations/" + organization + "/overrides";
    }

    private String flags() {
        return "/internal/admin/v1/organizations/" + organization + "/abuse-flags";
    }

    private String subject() {
        final String subject = "staff-" + UUID.randomUUID();
        subjects.add(subject);
        return subject;
    }

    private String support() {
        return staff("support");
    }

    private String admin() {
        return staff("admin");
    }

    private String staff(final String role) {
        final String subject = subject();
        return IDP.token(subject, List.of(STAFF_AUDIENCE), Map.of("amr", List.of("pwd", "otp"),
                ROLES, Map.of(role, Map.of("1", "staff.test")), "email", subject + "@staff.test"));
    }

    private List<Integer> auditStatuses(final @Nullable String subject) {
        return subject == null
                ? jdbc.queryForList("SELECT status FROM admin_audit WHERE staff_subject IS NULL AND path LIKE ?",
                        Integer.class, "%" + organization + "%")
                : jdbc.queryForList("SELECT status FROM admin_audit WHERE staff_subject = ?", Integer.class, subject);
    }

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    private HttpResponse<String> admin(final String method, final String path, final @Nullable String token,
            final @Nullable String body) throws IOException, InterruptedException {
        return send(server.port(), method, path, token, body);
    }

    private static HttpResponse<String> send(final int port, final String method, final String path,
            final @Nullable String token, final @Nullable String body) throws IOException, InterruptedException {
        final HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body));
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        }
    }

    private static JsonNode json(final HttpResponse<String> response) {
        return JSON.readTree(response.body());
    }
}
