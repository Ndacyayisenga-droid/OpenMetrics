package com.openmetrics.privacy;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.Jobs;
import com.openmetrics.identity.TestIdentityProvider;
import com.openmetrics.usage.UsageMetering;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Organization deletion from {@code DELETE /api/v1/organizations/{id}} to the end of the lifecycle: the members lose
 * access at once and the sites get their own deletion requests; the organization is deleted after them, without a grace
 * period. Also the refusals: a member who is not an owner, the caller's only organization and a renewing subscription.
 * Each test signs up new users; their requests, audit records and remaining rows are deleted afterwards.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class OrganizationDeletionIntegrationTests extends AbstractIntegrationTest {

    private static final TestIdentityProvider IDP = new TestIdentityProvider();

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** After the longest cache lifetime, so the query cache counts as settled. */
    private static final Clock LATER = Clock.offset(Clock.systemUTC(), Duration.ofMinutes(2));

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
    private DeletionRequests requests;

    @Autowired
    private DeletionTasks tasks;

    @Autowired
    private PostgresSiteData postgres;

    @Autowired
    private ClickHouseSiteData clickHouseData;

    /** Without object storage in this context: nothing to delete. */
    @Autowired
    private ObjectStorageSiteData objectStorageData;

    @Autowired
    private UsageMetering usage;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private Jobs jobs;

    @Autowired
    private JdbcTemplate jdbc;

    private final List<UUID> users = new ArrayList<>();

    private final List<UUID> organizations = new ArrayList<>();

    @BeforeEach
    void clearQueue() {
        DeletionQueue.clear(jdbc);
    }

    @AfterEach
    void deleteUsersAndTheirData() {
        for (final UUID user : users) {
            jdbc.update("""
                    DELETE FROM audit_log WHERE actor_id = ?
                       OR target_id IN (SELECT id FROM deletion_requests WHERE requested_by = ?)
                    """, user, user);
            jdbc.update("""
                    DELETE FROM deletion_tasks WHERE request_id IN (SELECT id FROM deletion_requests WHERE requested_by = ?)
                    """, user);
            jdbc.update("DELETE FROM deletion_requests WHERE requested_by = ?", user);
        }
        for (final UUID organization : organizations) {
            jdbc.update("DELETE FROM audit_log WHERE organization_id = ?", organization);
            jdbc.update("DELETE FROM sites WHERE organization_id = ?", organization);
            jdbc.update("DELETE FROM organizations WHERE id = ?", organization);
        }
        users.forEach(user -> jdbc.update("DELETE FROM users WHERE id = ?", user));
    }

    /** A signed-up user with their personal organization. */
    private record User(String token, UUID id, UUID personal) {
    }

    private User signedUp() throws IOException, InterruptedException {
        final String subject = "user-" + UUID.randomUUID();
        IDP.userinfo(subject, Map.of("sub", subject, "email", subject + "@example.com", "email_verified", true,
                "name", "Ada Lovelace"));
        final String token = IDP.token(subject);
        final UUID id = UUID.fromString(json(send("GET", "/api/v1/me", token, null)).get("id").asString());
        final UUID personal = UUID.fromString(json(send("GET", "/api/v1/organizations", token, null))
                .get("data").get(0).get("id").asString());
        users.add(id);
        organizations.add(personal);
        return new User(token, id, personal);
    }

    /** A further organization of the user, created through the API. */
    private UUID organizationOf(final User user) throws IOException, InterruptedException {
        final HttpResponse<String> created = send("POST", "/api/v1/organizations", user.token(),
                JSON.writeValueAsString(Map.of("name", "Client Ltd")));
        assertThat(created.statusCode()).as("status code of creating the organization (%s)", created.body())
                .isEqualTo(201);
        final UUID organization = UUID.fromString(json(created).get("id").asString());
        organizations.add(organization);
        return organization;
    }

    private UUID siteOf(final User user, final UUID organization) throws IOException, InterruptedException {
        final HttpResponse<String> created = send("POST", "/api/v1/organizations/" + organization + "/sites",
                user.token(), JSON.writeValueAsString(Map.of("name", "Shop", "timezone", "Europe/Berlin",
                        "hostnames", List.of("shop-" + UUID.randomUUID() + ".example.com"))));
        assertThat(created.statusCode()).as("status code of creating the site (%s)", created.body()).isEqualTo(201);
        return UUID.fromString(json(created).get("id").asString());
    }

    private void join(final User user, final UUID organization, final String role) {
        jdbc.update("INSERT INTO memberships (organization_id, user_id, role) VALUES (?, ?, ?)", organization,
                user.id(), role);
    }

    private HttpResponse<String> send(final String method, final String path, final String token,
            final @Nullable String body) throws IOException, InterruptedException {
        final HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .header("Idempotency-Key", UUID.randomUUID().toString())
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

    private DeletionScheduling scheduling() {
        return new DeletionScheduling(requests, usage, transactionManager, jobs, jdbc, Clock.systemUTC(),
                new PrivacyProperties(Duration.ofHours(24)));
    }

    private DeletionExecution execution() {
        return new DeletionExecution(requests, tasks, List.of(postgres, clickHouseData, new QueryCacheSiteData(LATER),
                objectStorageData), transactionManager, jobs, new SimpleMeterRegistry());
    }

    private DeletionStatus status(final UUID request) {
        return requests.find(request).orElseThrow().status();
    }

    private void verifyUntilDone(final DeletionExecution execution, final UUID request) throws InterruptedException {
        for (int i = 0; i < 60 && status(request) == DeletionStatus.VERIFYING; i++) {
            if (execution.verify() == 0) {
                Thread.sleep(500); // the ClickHouse mutations are still running
            }
        }
    }

    private long count(final String sql, final Object... arguments) {
        return Objects.requireNonNull(jdbc.queryForObject(sql, Long.class, arguments));
    }

    @Test
    void shouldRemoveTheMembersAtOnceAndDeleteTheOrganizationAfterItsSites() throws Exception {
        // GIVEN an owner's second organization with a site, another member and an open invitation
        final User owner = signedUp();
        final User member = signedUp();
        final UUID organization = organizationOf(owner);
        final UUID site = siteOf(owner, organization);
        join(member, organization, "editor");
        final HttpResponse<String> invited = send("POST", "/api/v1/organizations/" + organization + "/invitations",
                owner.token(), JSON.writeValueAsString(Map.of("email", "grace@example.com", "role", "viewer")));
        assertThat(invited.statusCode()).as("status code of the invitation (%s)", invited.body()).isEqualTo(201);

        // WHEN the owner deletes it
        final HttpResponse<String> deleted = send("DELETE", "/api/v1/organizations/" + organization, owner.token(),
                null);

        // THEN nobody reaches it any more, its site is being deleted, and the owner's other organization is untouched
        assertThat(deleted.statusCode()).as("status code (%s)", deleted.body()).isEqualTo(202);
        final JsonNode body = json(deleted);
        assertThat(body.get("scope").asString()).as("scope").isEqualTo("organization");
        assertThat(body.get("site_id").isNull()).as("site_id is null").isTrue();
        final UUID request = UUID.fromString(body.get("id").asString());
        for (final User user : List.of(owner, member)) {
            assertThat(send("GET", "/api/v1/organizations/" + organization, user.token(), null).statusCode())
                    .as("status code of GET the organization").isEqualTo(404);
        }
        assertThat(count("SELECT count(*) FROM memberships WHERE organization_id = ?", organization)).as("members")
                .isZero();
        assertThat(count("SELECT count(*) FROM invitations WHERE organization_id = ?", organization))
                .as("invitations").isZero();
        assertThat(jdbc.queryForObject("SELECT status FROM sites WHERE id = ?", String.class, site)).as("site status")
                .isEqualTo("deleting");
        final UUID siteRequest = jdbc.queryForObject(
                "SELECT id FROM deletion_requests WHERE scope = 'site' AND site_id = ?", UUID.class, site);
        assertThat(send("GET", "/api/v1/organizations/" + owner.personal(), owner.token(), null).statusCode())
                .as("status code of GET the personal organization").isEqualTo(200);

        // WHEN the scheduling job runs
        scheduling().scheduleRequested();

        // THEN the organization's request is scheduled at once, without a grace period
        assertThat(status(request)).as("status after scheduling").isEqualTo(DeletionStatus.SCHEDULED);
        assertThat(status(siteRequest)).as("status of the site's request").isEqualTo(DeletionStatus.SCHEDULED);

        // WHEN the execution job runs
        final DeletionExecution execution = execution();
        execution.execute();

        // THEN the site is deleted first, and the organization waits for it
        assertThat(status(request)).as("status while the site is deleted").isEqualTo(DeletionStatus.SCHEDULED);
        verifyUntilDone(execution, siteRequest);
        assertThat(status(siteRequest)).as("status of the site's request").isEqualTo(DeletionStatus.COMPLETED);

        // WHEN the execution job runs again
        execution.execute();
        verifyUntilDone(execution, request);

        // THEN the organization is gone, and the personal one remains
        assertThat(status(request)).as("status at the end").isEqualTo(DeletionStatus.COMPLETED);
        assertThat(count("SELECT count(*) FROM organizations WHERE id = ?", organization)).as("organization")
                .isZero();
        assertThat(count("SELECT count(*) FROM organizations WHERE id = ?", owner.personal()))
                .as("personal organization").isOne();
    }

    @Test
    void shouldRefuseAMemberWhoIsNotAnOwnerAndTheCallersOnlyOrganization() throws Exception {
        // GIVEN
        final User owner = signedUp();
        final User admin = signedUp();
        final User loner = signedUp();
        final UUID organization = organizationOf(owner);
        join(admin, organization, "admin");

        // WHEN / THEN an admin may not delete it
        final HttpResponse<String> byAdmin = send("DELETE", "/api/v1/organizations/" + organization, admin.token(),
                null);
        assertThat(byAdmin.statusCode()).as("status code by an admin").isEqualTo(403);

        // WHEN / THEN nor may a user delete their only organization
        final HttpResponse<String> only = send("DELETE", "/api/v1/organizations/" + loner.personal(), loner.token(),
                null);
        assertThat(only.statusCode()).as("status code of the only organization").isEqualTo(409);
        assertThat(json(only).get("code").asString()).as("reason code").isEqualTo("conflict");

        // THEN nothing changed
        assertThat(count("SELECT count(*) FROM deletion_requests WHERE organization_id IN (?, ?)", organization,
                loner.personal())).as("deletion requests").isZero();
        assertThat(count("SELECT count(*) FROM memberships WHERE organization_id = ?", organization)).as("members")
                .isEqualTo(2);
    }

    @Test
    void shouldRefuseWhileTheSubscriptionRenewsAndDeleteOnceItIsSetToEnd() throws Exception {
        // GIVEN an organization with a renewing subscription
        final User owner = signedUp();
        final UUID organization = organizationOf(owner);
        final String marker = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO billing_customers (organization_id, stripe_customer_id) VALUES (?, ?)",
                organization, "cus_" + marker);
        jdbc.update("""
                INSERT INTO billing_subscriptions (organization_id, stripe_subscription_id, status, cancel_at_period_end)
                VALUES (?, ?, 'active', false)
                """, organization, "sub_" + marker);

        // WHEN
        final HttpResponse<String> refused = send("DELETE", "/api/v1/organizations/" + organization, owner.token(),
                null);

        // THEN
        assertThat(refused.statusCode()).as("status code").isEqualTo(409);
        assertThat(json(refused).get("code").asString()).as("reason code").isEqualTo("subscription_active");
        assertThat(count("SELECT count(*) FROM memberships WHERE organization_id = ?", organization)).as("members")
                .isOne();

        // WHEN the subscription is set to end at the end of its period
        jdbc.update("UPDATE billing_subscriptions SET cancel_at_period_end = true WHERE organization_id = ?",
                organization);
        final HttpResponse<String> deleted = send("DELETE", "/api/v1/organizations/" + organization, owner.token(),
                null);

        // THEN
        assertThat(deleted.statusCode()).as("status code once it ends (%s)", deleted.body()).isEqualTo(202);
    }
}
