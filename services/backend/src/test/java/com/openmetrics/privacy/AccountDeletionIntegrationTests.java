package com.openmetrics.privacy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.ClickHouse;
import com.openmetrics.Jobs;
import com.openmetrics.identity.TestIdentityProvider;
import com.openmetrics.usage.UsageMetering;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import javax.sql.DataSource;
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
 * Account deletion from {@code DELETE /api/v1/me} to the end of the lifecycle: the account is blocked at once, waits
 * for the grace period, then its sites are deleted through site deletion requests and finally the account with its
 * organization. Also the cancellation by support during the grace period ({@code db/runbooks}), and the refusals.
 * Each test signs up new users; their requests, audit records and remaining rows are deleted afterwards.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class AccountDeletionIntegrationTests extends AbstractIntegrationTest {

    private static final TestIdentityProvider IDP = new TestIdentityProvider();

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")
            .withZone(ZoneOffset.UTC);

    private static final Duration GRACE_PERIOD = Duration.ofHours(24);

    /** After the grace period and the longest cache lifetime. */
    private static final Clock AFTER_GRACE = Clock.offset(Clock.systemUTC(), GRACE_PERIOD.plusMinutes(2));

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

    @Autowired
    @ClickHouse
    private DataSource clickHouseSource;

    private JdbcTemplate clickHouse;

    private final List<UUID> users = new ArrayList<>();

    private final List<UUID> organizations = new ArrayList<>();

    @BeforeEach
    void connectClickHouse() {
        clickHouse = new JdbcTemplate(clickHouseSource);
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
            jdbc.update("DELETE FROM organizations WHERE id = ?", organization);
        }
        users.forEach(user -> jdbc.update("DELETE FROM users WHERE id = ?", user));
    }

    /** A signed-up user with their organization, and a site in it created through the API. */
    private record Account(String token, UUID id, UUID organization, UUID site) {
    }

    private Account signedUpWithSite() throws IOException, InterruptedException {
        final String subject = "user-" + UUID.randomUUID();
        IDP.userinfo(subject, Map.of("sub", subject, "email", subject + "@example.com", "email_verified", true,
                "name", "Ada Lovelace"));
        final String token = IDP.token(subject);
        final UUID id = UUID.fromString(json(send("GET", "/api/v1/me", token, null)).get("id").asString());
        final UUID organization = UUID.fromString(json(send("GET", "/api/v1/organizations", token, null))
                .get("data").get(0).get("id").asString());
        users.add(id);
        organizations.add(organization);
        final HttpResponse<String> created = send("POST", "/api/v1/organizations/" + organization + "/sites", token,
                JSON.writeValueAsString(Map.of("name", "Shop", "timezone", "Europe/Berlin",
                        "hostnames", List.of(subject + ".example.com"))));
        assertThat(created.statusCode()).as("status code of creating the site (%s)", created.body()).isEqualTo(201);
        return new Account(token, id, organization, UUID.fromString(json(created).get("id").asString()));
    }

    private HttpResponse<String> send(final String method, final String path, final String token,
            final @Nullable String body) throws IOException, InterruptedException {
        final HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body))
                .build();
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        }
    }

    private static JsonNode json(final HttpResponse<String> response) {
        return JSON.readTree(response.body());
    }

    private DeletionRequest deleteAccount(final Account account) throws IOException, InterruptedException {
        final HttpResponse<String> response = send("DELETE", "/api/v1/me", account.token(), null);
        assertThat(response.statusCode()).as("status code of DELETE /api/v1/me (%s)", response.body()).isEqualTo(202);
        return requests.find(UUID.fromString(json(response).get("id").asString())).orElseThrow();
    }

    private DeletionScheduling scheduling(final Clock clock) {
        return new DeletionScheduling(requests, usage, transactionManager, jobs, jdbc, clock, new PrivacyProperties(GRACE_PERIOD));
    }

    private DeletionExecution execution() {
        return new DeletionExecution(requests, tasks, List.of(postgres, clickHouseData, new QueryCacheSiteData(AFTER_GRACE),
                objectStorageData),
                transactionManager, jobs, new SimpleMeterRegistry());
    }

    private DeletionStatus status(final UUID request) {
        return requests.find(request).orElseThrow().status();
    }

    /** The user's site deletion requests. */
    private List<DeletionRequest> siteRequests(final UUID user) {
        return jdbc.queryForList("SELECT id FROM deletion_requests WHERE scope = 'site' AND requested_by = ?",
                UUID.class, user).stream().map(id -> requests.find(id).orElseThrow()).toList();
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

    /** Runs the runbook as psql would, with its variables set. Tests run in services/backend. */
    private int cancelWithTheRunbook(final UUID request, final UUID staff) throws IOException {
        final String sql = Files.readString(Path.of("../../db/runbooks/cancel-account-deletion.sql"))
                .replace(":'request_id'", "'" + request + "'")
                .replace(":'staff_id'", "'" + staff + "'");
        return jdbc.update(sql);
    }

    @Test
    void shouldBlockTheAccountAndDeleteItsDataThroughTheLifecycle() throws IOException, InterruptedException {
        // GIVEN: an account with a site that has an event in ClickHouse
        final Account account = signedUpWithSite();
        final Instant now = Instant.now();
        clickHouse.update("""
                INSERT INTO events (site_id, environment, local_date, timestamp, received_at, event_id, name, is_bot,
                    validation_status, ingest_version)
                VALUES (?, 'production', ?, ?, ?, ?, 'pageview', false, 'valid', 'test')
                """, account.site().toString(), now.atZone(ZoneOffset.UTC).toLocalDate().toString(),
                TIMESTAMP.format(now), TIMESTAMP.format(now), UUID.randomUUID().toString());

        // WHEN the user deletes the account
        final HttpResponse<String> deleted = send("DELETE", "/api/v1/me", account.token(), null);

        // THEN it is blocked at once, and nothing is deleted yet
        assertThat(deleted.statusCode()).as("status code (%s)", deleted.body()).isEqualTo(202);
        final JsonNode body = json(deleted);
        assertThat(body.get("scope").asString()).as("scope").isEqualTo("account");
        assertThat(body.get("site_id").isNull()).as("site_id is null").isTrue();
        assertThat(body.get("status").asString()).as("status").isEqualTo("requested");
        final UUID request = UUID.fromString(body.get("id").asString());
        for (final String path : List.of("/api/v1/me", "/api/v1/organizations")) {
            final HttpResponse<String> refused = send("GET", path, account.token(), null);
            assertThat(refused.statusCode()).as("status code of GET %s", path).isEqualTo(403);
            assertThat(json(refused).get("code").asString()).as("reason code of GET %s", path)
                    .isEqualTo("account_disabled");
        }
        assertThat(postgres.holdsData(requests.find(request).orElseThrow())).as("account data before the deletion")
                .isTrue();

        // WHEN the scheduling job runs within the grace period
        scheduling(Clock.systemUTC()).scheduleRequested();

        // THEN the request waits, and the site is untouched
        assertThat(status(request)).as("status within the grace period").isEqualTo(DeletionStatus.REQUESTED);
        assertThat(siteRequests(account.id())).as("site deletion requests within the grace period").isEmpty();

        // WHEN the grace period has passed
        scheduling(AFTER_GRACE).scheduleRequested();

        // THEN the account is scheduled with a deletion request for its site, which hides the site
        assertThat(status(request)).as("status after the grace period").isEqualTo(DeletionStatus.SCHEDULED);
        final List<DeletionRequest> siteRequests = siteRequests(account.id());
        assertThat(siteRequests).as("site deletion requests").extracting(DeletionRequest::siteId)
                .containsExactly(account.site());
        final UUID siteRequest = siteRequests.getFirst().id();
        assertThat(jdbc.queryForObject("SELECT status FROM sites WHERE id = ?", String.class, account.site()))
                .as("site status").isEqualTo("deleting");

        // WHEN the jobs run: the site deletion first, the account only once the site is gone
        scheduling(AFTER_GRACE).scheduleRequested();
        final DeletionExecution execution = execution();
        assertThat(execution.execute()).as("requests started with the site still there").isEqualTo(1);
        assertThat(status(request)).as("account status while its site is deleted").isEqualTo(DeletionStatus.SCHEDULED);
        verifyUntilDone(execution, siteRequest);
        assertThat(status(siteRequest)).as("site request status").isEqualTo(DeletionStatus.COMPLETED);
        assertThat(execution.execute()).as("requests started once the site is gone").isEqualTo(1);
        verifyUntilDone(execution, request);

        // THEN everything of the account is gone, except the deletion requests, the audit records and the ledger
        assertThat(status(request)).as("account request status").isEqualTo(DeletionStatus.COMPLETED);
        assertThat(count("SELECT count(*) FROM users WHERE id = ?", account.id())).as("users").isZero();
        assertThat(count("SELECT count(*) FROM memberships WHERE user_id = ?", account.id())).as("memberships").isZero();
        assertThat(count("SELECT count(*) FROM organizations WHERE id = ?", account.organization())).as("organizations")
                .isZero();
        assertThat(count("SELECT count(*) FROM sites WHERE id = ?", account.site())).as("sites").isZero();
        assertThat(count("SELECT count(*) FROM idempotency_keys WHERE user_id = ?", account.id())).as("idempotency keys")
                .isZero();
        assertThat(clickHouse.queryForObject("SELECT count() FROM events WHERE site_id = toUUID(?)", Long.class,
                account.site().toString())).as("events").isZero();
        assertThat(jdbc.queryForList("""
                SELECT action || ' ' || coalesce(details ->> 'to', details ->> 'scope') FROM audit_log
                WHERE target_id = ? ORDER BY occurred_at, id
                """, String.class, request)).as("audit records of the account request").containsExactly(
                "deletion_request.created account",
                "deletion_request.status_changed scheduled",
                "deletion_request.status_changed running",
                "deletion_request.status_changed verifying",
                "deletion_request.status_changed completed");
    }

    @Test
    void shouldLetSupportCancelDuringTheGracePeriod() throws IOException, InterruptedException {
        // GIVEN
        final Account account = signedUpWithSite();
        final UUID request = deleteAccount(account).id();
        final UUID staff = UUID.randomUUID();

        // WHEN
        final int cancelled = cancelWithTheRunbook(request, staff);
        scheduling(AFTER_GRACE).scheduleRequested();

        // THEN the account works again with its site, and nothing is deleted later
        assertThat(cancelled).as("audit records written by the runbook").isEqualTo(1);
        assertThat(status(request)).as("status").isEqualTo(DeletionStatus.CANCELLED);
        assertThat(send("GET", "/api/v1/me", account.token(), null).statusCode()).as("status code of GET /api/v1/me")
                .isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT status FROM sites WHERE id = ?", String.class, account.site()))
                .as("site status").isEqualTo("active");
        assertThat(siteRequests(account.id())).as("site deletion requests").isEmpty();
        assertThat(jdbc.queryForObject("""
                SELECT actor_type || ' ' || (details ->> 'to') || ' ' || (details ->> 'account_unblocked') FROM audit_log
                WHERE target_id = ? AND actor_id = ?
                """, String.class, request, staff)).as("audit record of the cancellation").isEqualTo("staff cancelled true");

        // WHEN the user deletes the account again
        final HttpResponse<String> again = send("DELETE", "/api/v1/me", account.token(), null);

        // THEN a new request is made
        assertThat(again.statusCode()).as("status code of the second deletion").isEqualTo(202);
    }

    @Test
    void shouldNotCancelOnceTheGracePeriodHasPassed() throws IOException, InterruptedException {
        // GIVEN
        final Account account = signedUpWithSite();
        final UUID request = deleteAccount(account).id();
        scheduling(AFTER_GRACE).scheduleRequested();

        // WHEN
        final int cancelled = cancelWithTheRunbook(request, UUID.randomUUID());

        // THEN
        assertThat(cancelled).as("audit records written by the runbook").isZero();
        assertThat(status(request)).as("status").isEqualTo(DeletionStatus.SCHEDULED);
        assertThat(send("GET", "/api/v1/me", account.token(), null).statusCode()).as("status code of GET /api/v1/me")
                .isEqualTo(403);
    }

    @Test
    void shouldRefuseASecondDeletionOfABlockedAccount() throws IOException, InterruptedException {
        // GIVEN
        final Account account = signedUpWithSite();
        deleteAccount(account);

        // WHEN
        final HttpResponse<String> again = send("DELETE", "/api/v1/me", account.token(), null);

        // THEN
        assertThat(again.statusCode()).as("status code").isEqualTo(403);
        assertThat(json(again).get("code").asString()).as("reason code").isEqualTo("account_disabled");
        assertThat(count("SELECT count(*) FROM deletion_requests WHERE requested_by = ?", account.id()))
                .as("deletion requests").isEqualTo(1);
    }

    @Test
    void shouldRefuseWhileAnOrganizationItWouldDeleteHasARenewingSubscription()
            throws IOException, InterruptedException {
        // GIVEN the account's own organization pays for a plan
        final Account account = signedUpWithSite();
        final String marker = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO billing_customers (organization_id, stripe_customer_id) VALUES (?, ?)",
                account.organization(), "cus_" + marker);
        jdbc.update("""
                INSERT INTO billing_subscriptions (organization_id, stripe_subscription_id, status, cancel_at_period_end)
                VALUES (?, ?, 'active', false)
                """, account.organization(), "sub_" + marker);

        // WHEN
        final HttpResponse<String> refused = send("DELETE", "/api/v1/me", account.token(), null);

        // THEN nothing is deleted or blocked
        assertThat(refused.statusCode()).as("status code").isEqualTo(409);
        assertThat(json(refused).get("code").asString()).as("reason code").isEqualTo("subscription_active");
        assertThat(send("GET", "/api/v1/me", account.token(), null).statusCode()).as("status code of GET /api/v1/me")
                .isEqualTo(200);
        assertThat(count("SELECT count(*) FROM deletion_requests WHERE requested_by = ?", account.id()))
                .as("deletion requests").isZero();

        // WHEN the subscription is set to end at the end of its period, the account can be deleted
        jdbc.update("UPDATE billing_subscriptions SET cancel_at_period_end = true WHERE organization_id = ?",
                account.organization());
        final HttpResponse<String> deleted = send("DELETE", "/api/v1/me", account.token(), null);

        // THEN
        assertThat(deleted.statusCode()).as("status code once it ends (%s)", deleted.body()).isEqualTo(202);
    }

    @Test
    void shouldNotRefuseForASubscriptionThatEndedOrBelongsToASharedOrganization()
            throws IOException, InterruptedException {
        // GIVEN an ended subscription of the account's organization, and a renewing one of an organization it is
        // only a viewer of, which is not deleted with the account
        final Account account = signedUpWithSite();
        final Account other = signedUpWithSite();
        jdbc.update("INSERT INTO memberships (organization_id, user_id, role) VALUES (?, ?, 'viewer')",
                other.organization(), account.id());
        final String marker = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO billing_customers (organization_id, stripe_customer_id) VALUES (?, ?), (?, ?)",
                account.organization(), "cus_a" + marker, other.organization(), "cus_b" + marker);
        jdbc.update("""
                INSERT INTO billing_subscriptions (organization_id, stripe_subscription_id, status)
                VALUES (?, ?, 'canceled'), (?, ?, 'active')
                """, account.organization(), "sub_a" + marker, other.organization(), "sub_b" + marker);

        // WHEN
        final HttpResponse<String> deleted = send("DELETE", "/api/v1/me", account.token(), null);

        // THEN
        assertThat(deleted.statusCode()).as("status code (%s)", deleted.body()).isEqualTo(202);
    }

    @Test
    void shouldRefuseTheOnlyOwnerOfAnOrganizationWithOtherMembers() throws IOException, InterruptedException {
        // GIVEN: another user is a viewer of the account's organization
        final Account account = signedUpWithSite();
        final Account viewer = signedUpWithSite();
        jdbc.update("INSERT INTO memberships (organization_id, user_id, role) VALUES (?, ?, 'viewer')",
                account.organization(), viewer.id());

        // WHEN
        final HttpResponse<String> response = send("DELETE", "/api/v1/me", account.token(), null);

        // THEN
        assertThat(response.statusCode()).as("status code").isEqualTo(409);
        assertThat(json(response).get("code").asString()).as("reason code").isEqualTo("conflict");
        assertThat(send("GET", "/api/v1/me", account.token(), null).statusCode()).as("status code of GET /api/v1/me")
                .isEqualTo(200);
        assertThat(count("SELECT count(*) FROM deletion_requests WHERE requested_by = ?", account.id()))
                .as("deletion requests").isZero();

        // WHEN the viewer deletes their own account instead
        final DeletionRequest request = deleteAccount(viewer);
        scheduling(AFTER_GRACE).scheduleRequested();

        // THEN only the viewer's own organization's site is deleted, not the shared one's
        assertThat(status(request.id())).as("status").isEqualTo(DeletionStatus.SCHEDULED);
        assertThat(siteRequests(viewer.id())).as("site deletion requests").extracting(DeletionRequest::siteId)
                .containsExactly(viewer.site());
    }

    @Test
    void shouldDeleteTheSitesOfEveryOrganizationTheUserAloneBelongsTo() throws IOException, InterruptedException {
        // GIVEN: a user with a second organization of their own, and a viewer of someone else's
        final Account account = signedUpWithSite();
        final HttpResponse<String> client = send("POST", "/api/v1/organizations", account.token(),
                JSON.writeValueAsString(Map.of("name", "Client Ltd")));
        assertThat(client.statusCode()).as("status code of creating the organization (%s)", client.body()).isEqualTo(201);
        final UUID second = UUID.fromString(json(client).get("id").asString());
        organizations.add(second);
        final HttpResponse<String> site = send("POST", "/api/v1/organizations/" + second + "/sites", account.token(),
                JSON.writeValueAsString(Map.of("name", "Client shop", "timezone", "Europe/Berlin",
                        "hostnames", List.of("client-" + account.id() + ".example.com"))));
        assertThat(site.statusCode()).as("status code of creating the site (%s)", site.body()).isEqualTo(201);
        final Account other = signedUpWithSite();
        jdbc.update("INSERT INTO memberships (organization_id, user_id, role) VALUES (?, ?, 'viewer')",
                other.organization(), account.id());

        // WHEN
        final DeletionRequest request = deleteAccount(account);
        scheduling(AFTER_GRACE).scheduleRequested();

        // THEN the sites of both of the user's own organizations are deleted, not the other one's
        assertThat(status(request.id())).as("status").isEqualTo(DeletionStatus.SCHEDULED);
        assertThat(siteRequests(account.id())).as("site deletion requests").extracting(DeletionRequest::siteId)
                .containsExactlyInAnyOrder(account.site(), UUID.fromString(json(site).get("id").asString()));
        assertThat(jdbc.queryForObject("SELECT status FROM sites WHERE id = ?", String.class, other.site()))
                .as("the other organization's site").isEqualTo("active");
    }

    @Test
    void shouldRefuseTheOnlyOwnerOfASecondOrganizationWithOtherMembers() throws IOException, InterruptedException {
        // GIVEN: a member in the user's second organization, not in their personal one
        final Account account = signedUpWithSite();
        final UUID second = UUID.fromString(json(send("POST", "/api/v1/organizations", account.token(),
                JSON.writeValueAsString(Map.of("name", "Client Ltd")))).get("id").asString());
        organizations.add(second);
        final Account viewer = signedUpWithSite();
        jdbc.update("INSERT INTO memberships (organization_id, user_id, role) VALUES (?, ?, 'viewer')", second,
                viewer.id());

        // WHEN
        final HttpResponse<String> response = send("DELETE", "/api/v1/me", account.token(), null);

        // THEN
        assertThat(response.statusCode()).as("status code").isEqualTo(409);
    }

    @Test
    void shouldNeverDeleteAnActiveAccountOrAnOrganizationWithSites() throws IOException, InterruptedException {
        // GIVEN: an account request whose site is still there, and one whose account is active again
        final Account withSite = signedUpWithSite();
        final DeletionRequest siteLeft = deleteAccount(withSite);
        final Account unblocked = signedUpWithSite();
        final DeletionRequest active = deleteAccount(unblocked);
        jdbc.update("UPDATE users SET disabled_at = NULL WHERE id = ?", unblocked.id());
        jdbc.update("DELETE FROM sites WHERE id = ?", unblocked.site());

        // WHEN / THEN: the organization with a site is refused as a whole
        assertThatThrownBy(() -> postgres.delete(List.of(siteLeft))).as("deleting an organization with a site")
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("still has sites");
        assertThat(count("SELECT count(*) FROM organizations WHERE id = ?", withSite.organization()))
                .as("organization with a site").isEqualTo(1);

        // WHEN / THEN: the active user stays with their organization, and the verification reports it
        postgres.delete(List.of(active));
        assertThat(count("SELECT count(*) FROM users WHERE id = ?", unblocked.id())).as("active user").isEqualTo(1);
        assertThat(count("SELECT count(*) FROM organizations WHERE id = ?", unblocked.organization()))
                .as("organization of the active user").isEqualTo(1);
        assertThat(postgres.holdsData(active)).as("verification of the active user").isTrue();
    }
}
