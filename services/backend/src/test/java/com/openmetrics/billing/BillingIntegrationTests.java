package com.openmetrics.billing;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.identity.TestIdentityProvider;
import com.openmetrics.plans.Allowance;
import com.openmetrics.plans.Feature;
import com.openmetrics.plans.Plan;
import com.openmetrics.plans.Subscriptions;
import com.openmetrics.plans.TestPlans;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterAll;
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
 * Billing end to end against a stub of Stripe's API that records the requests it gets and serves the subscriptions a
 * test sets: checkout with a trial, Stripe Tax and the billing details at Stripe; the subscription lifecycle from
 * signed webhook events (trial, paid, plan change, failed payments, cancellation at the end of the period, ended); a
 * replayed event changing nothing; refused signatures; the portal; and the conflicts.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
        // An SMTP server, so emails are queued as jobs; nothing listens there.
        "spring.mail.host=localhost",
        "spring.mail.port=9",
        "openmetrics.billing.stripe-secret-key=sk_test_billing",
        "openmetrics.billing.stripe-webhook-secret=" + BillingIntegrationTests.SECRET,
        "openmetrics.billing.prices=billing_team:price_team,billing_business:price_business",
        "openmetrics.billing.trial-days=14",
        "openmetrics.billing.early-access-coupon=" + BillingIntegrationTests.COUPON})
class BillingIntegrationTests extends AbstractIntegrationTest {

    static final String SECRET = "whsec_billing_tests";

    static final String COUPON = "coupon_early_access";

    private static final TestIdentityProvider IDP = new TestIdentityProvider();

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final StripeStub STRIPE = new StripeStub();

    @DynamicPropertySource
    static void services(final DynamicPropertyRegistry registry) {
        registry.add("openmetrics.identity.issuer", () -> TestIdentityProvider.ISSUER);
        registry.add("openmetrics.identity.audience", () -> TestIdentityProvider.AUDIENCE);
        registry.add("openmetrics.identity.jwk-set-uri", () -> IDP.url() + "/jwks");
        registry.add("openmetrics.identity.userinfo-uri", () -> IDP.url() + "/userinfo");
        registry.add("openmetrics.billing.stripe-api-url", STRIPE::url);
    }

    @AfterAll
    static void stopStripe() {
        STRIPE.stop();
    }

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private Subscriptions subscriptions;

    @Autowired
    private EarlyAccessEnding earlyAccessEnding;

    private String owner;

    private String ownerEmail;

    private UUID organization;

    private final AtomicInteger events = new AtomicInteger();

    @BeforeEach
    void signUp() throws IOException, InterruptedException {
        final TestPlans plans = new TestPlans(jdbc);
        plans.ensure("billing_team", "Team", Map.of(Feature.EVENTS, 1_000_000L, Feature.API_KEYS, 50L));
        plans.ensure("billing_business", "Business", Map.of(Feature.EVENTS, 10_000_000L, Feature.API_KEYS, 50L));
        final String subject = "billing-" + UUID.randomUUID();
        ownerEmail = subject + "@example.com";
        IDP.userinfo(subject, Map.of("sub", subject, "email", ownerEmail, "email_verified", true, "name", "Ada"));
        owner = IDP.token(subject);
        organization = UUID.fromString(json(send("GET", "/api/v1/organizations", owner, null)).get("data").get(0)
                .get("id").asString());
        STRIPE.requests.clear();
    }

    private HttpResponse<String> send(final String method, final String path, final String token,
            final @Nullable String body) throws IOException, InterruptedException {
        final HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body));
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        }
    }

    /** Sends a webhook event as Stripe does: signed now with the endpoint's secret, unless a header is given. */
    private HttpResponse<String> webhook(final String body, final @Nullable String signature)
            throws IOException, InterruptedException {
        final byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        final HttpRequest request = HttpRequest.newBuilder(
                        URI.create("http://localhost:" + port + StripeEventBody.PATH))
                .header("Content-Type", "application/json; charset=utf-8")
                .header("Stripe-Signature", signature != null ? signature
                        : StripeSignature.header(Instant.now().getEpochSecond(), bytes, SECRET))
                .POST(HttpRequest.BodyPublishers.ofByteArray(bytes))
                .build();
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        }
    }

    /** A Stripe event, with a new id, whose data object is given; formatted like Stripe's, with a trailing newline. */
    private String event(final String type, final Map<String, Object> object) {
        final Map<String, Object> event = new LinkedHashMap<>();
        event.put("id", "evt_" + UUID.randomUUID().toString().replace("-", ""));
        event.put("object", "event");
        event.put("api_version", StripeClient.API_VERSION);
        event.put("created", Instant.now().getEpochSecond());
        event.put("livemode", false);
        event.put("type", type);
        event.put("data", Map.of("object", object));
        return JSON.writerWithDefaultPrettyPrinter().writeValueAsString(event) + "\n";
    }

    private static JsonNode json(final HttpResponse<String> response) {
        return JSON.readTree(response.body());
    }

    private JsonNode billing() throws IOException, InterruptedException {
        final HttpResponse<String> response = send("GET", "/api/v1/organizations/" + organization + "/billing", owner,
                null);
        assertThat(response.statusCode()).as("status code of getBilling (%s)", response.body()).isEqualTo(200);
        return json(response);
    }

    private HttpResponse<String> checkout(final String planId) throws IOException, InterruptedException {
        return send("POST", "/api/v1/organizations/" + organization + "/billing/checkout", owner,
                "{\"plan_id\":\"" + planId + "\"}");
    }

    private String customer() {
        return jdbc.queryForObject("SELECT stripe_customer_id FROM billing_customers WHERE organization_id = ?",
                String.class, organization);
    }

    /** The templates of the emails queued for the owner, oldest first. */
    private List<String> emails() {
        return jdbc.queryForList("""
                SELECT payload->>'template' FROM jobs WHERE type = 'email' AND payload->>'to' = ?
                ORDER BY created_at, id
                """, String.class, ownerEmail);
    }

    @Test
    void shouldFollowTheSubscriptionFromTrialToPaidToAnotherPlanToFailedPaymentsToItsEnd() throws Exception {
        // GIVEN an organization without a subscription
        final JsonNode before = billing();
        assertThat(before.get("enabled").asBoolean()).as("enabled").isTrue();
        assertThat(before.get("status").asString()).as("status before").isEqualTo("none");
        assertThat(before.get("trial_available").asBoolean()).as("trial available before").isTrue();
        assertThat(before.get("can_manage").asBoolean()).as("the owner can manage").isTrue();
        assertThat(before.get("plans").findValuesAsString("id")).as("plans offered")
                .containsExactly("billing_team", "billing_business");

        // WHEN the owner opens checkout for Team
        final HttpResponse<String> checkout = checkout("billing_team");

        // THEN a customer is created at Stripe and a session with a trial, Stripe Tax and the billing details
        assertThat(checkout.statusCode()).as("status code of checkout (%s)", checkout.body()).isEqualTo(201);
        assertThat(json(checkout).get("url").asString()).startsWith("https://checkout.stripe.test/");
        final Map<String, String> customerForm = STRIPE.form("/v1/customers");
        assertThat(customerForm).as("customer").containsEntry("metadata[organization_id]", organization.toString());
        final Map<String, String> session = STRIPE.form("/v1/checkout/sessions");
        assertThat(session).as("checkout session")
                .containsEntry("mode", "subscription")
                .containsEntry("customer", customer())
                .containsEntry("client_reference_id", organization.toString())
                .containsEntry("line_items[0][price]", "price_team")
                .containsEntry("subscription_data[trial_period_days]", "14")
                .containsEntry("discounts[0][coupon]", COUPON)
                .containsEntry("automatic_tax[enabled]", "true")
                .containsEntry("tax_id_collection[enabled]", "true")
                .containsEntry("billing_address_collection", "required")
                .containsEntry("success_url", "http://localhost:3000/billing?checkout=success");
        assertThat(session.keySet()).as("no card or bank data is sent")
                .noneMatch(key -> key.contains("card") || key.contains("bank") || key.contains("payment_method"));
        assertThat(billing().get("plan").get("id").asString()).as("plan before Stripe reports the subscription")
                .isNotEqualTo("billing_team");

        // WHEN Stripe reports the completed checkout with the subscription in its trial
        final Instant trialEnd = Instant.parse("2031-01-15T10:00:00Z");
        STRIPE.subscription("sub_lifecycle", customer(), "trialing", "price_team", trialEnd, trialEnd, false);
        final String completed = event("checkout.session.completed", Map.of("id", "cs_test_1", "object",
                "checkout.session", "subscription", "sub_lifecycle", "customer", customer()));
        assertThat(webhook(completed, null).statusCode()).as("status code of the checkout event").isEqualTo(200);

        // THEN the organization is on Team in its trial, and checkout offers no further trial
        JsonNode state = billing();
        assertThat(state.get("plan").get("id").asString()).as("plan in the trial").isEqualTo("billing_team");
        assertThat(state.get("status").asString()).as("status in the trial").isEqualTo("trialing");
        assertThat(state.get("trial_ends_at").asString()).as("trial end").isEqualTo("2031-01-15T10:00:00Z");
        assertThat(state.get("trial_available").asBoolean()).as("trial available after one").isFalse();

        // WHEN Stripe says the trial ends in three days, in two events (as after a resend)
        for (int i = 0; i < 2; i++) {
            assertThat(webhook(event("customer.subscription.trial_will_end", Map.of("id", "sub_lifecycle",
                    "object", "subscription")), null).statusCode()).as("status code of trial_will_end").isEqualTo(200);
        }

        // THEN the owners are told once, by email and in the app
        assertThat(emails()).as("emails before the trial ends").containsExactly("billing-trial-ending");
        assertThat(jdbc.queryForObject("""
                SELECT payload->'variables'->>'trial_ends' FROM jobs WHERE type = 'email' AND payload->>'to' = ?
                """, String.class, ownerEmail)).as("the email names the day").isEqualTo("15 January 2031");
        assertThat(jdbc.queryForList("SELECT kind FROM notifications WHERE organization_id = ? AND in_app",
                String.class, organization)).as("notifications").containsExactly("billing_trial_ending");

        // WHEN the same event is delivered again after the subscription changed at Stripe
        STRIPE.subscription("sub_lifecycle", customer(), "canceled", "price_team", trialEnd, trialEnd, false);
        final HttpResponse<String> replayed = webhook(completed, null);

        // THEN it is acknowledged and changes nothing
        assertThat(replayed.statusCode()).as("status code of the replayed event").isEqualTo(200);
        assertThat(billing().get("status").asString()).as("status after the replay").isEqualTo("trialing");
        assertThat(billing().get("plan").get("id").asString()).as("plan after the replay").isEqualTo("billing_team");

        // WHEN the trial ends with a payment
        final Instant periodEnd = Instant.parse("2031-02-15T10:00:00Z");
        STRIPE.subscription("sub_lifecycle", customer(), "active", "price_team", trialEnd, periodEnd, false);
        webhook(event("invoice.paid", invoice("sub_lifecycle", 1)), null);

        // THEN
        state = billing();
        assertThat(state.get("status").asString()).as("status when paid").isEqualTo("active");
        assertThat(state.get("current_period_ends_at").asString()).as("period end")
                .isEqualTo("2031-02-15T10:00:00Z");

        // WHEN the owner changes to Business in the portal
        STRIPE.subscription("sub_lifecycle", customer(), "active", "price_business", trialEnd, periodEnd, false);
        webhook(event("customer.subscription.updated", Map.of("id", "sub_lifecycle", "object", "subscription")), null);

        // THEN
        assertThat(billing().get("plan").get("id").asString()).as("plan after the change")
                .isEqualTo("billing_business");

        // WHEN a payment fails, and Stripe's retry fails again
        STRIPE.subscription("sub_lifecycle", customer(), "past_due", "price_business", trialEnd, periodEnd, false);
        webhook(event("invoice.payment_failed", invoice("sub_lifecycle", 1)), null);
        webhook(event("invoice.payment_failed", invoice("sub_lifecycle", 2)), null);

        // THEN the plan stays while Stripe retries, and the owner is emailed once
        state = billing();
        assertThat(state.get("status").asString()).as("status while retrying").isEqualTo("past_due");
        assertThat(state.get("plan").get("id").asString()).as("plan while retrying").isEqualTo("billing_business");
        assertThat(emails()).as("emails after the failed payments").containsExactly("billing-trial-ending",
                "billing-payment-failed");

        // WHEN the owner cancels at the end of the period
        STRIPE.subscription("sub_lifecycle", customer(), "active", "price_business", trialEnd, periodEnd, true);
        webhook(event("customer.subscription.updated", Map.of("id", "sub_lifecycle", "object", "subscription")), null);

        // THEN the subscription runs until then
        state = billing();
        assertThat(state.get("cancel_at_period_end").asBoolean()).as("cancel at period end").isTrue();
        assertThat(state.get("plan").get("id").asString()).as("plan until the end").isEqualTo("billing_business");

        // WHEN the period ends
        STRIPE.subscription("sub_lifecycle", customer(), "canceled", "price_business", trialEnd, periodEnd, true);
        webhook(event("customer.subscription.deleted", Map.of("id", "sub_lifecycle", "object", "subscription")), null);

        // THEN the organization is on the default plan again, and the owner is told
        state = billing();
        assertThat(state.get("status").asString()).as("status at the end").isEqualTo("canceled");
        assertThat(state.get("plan").get("id").asString()).as("plan at the end")
                .isNotIn("billing_team", "billing_business");
        assertThat(emails()).as("emails at the end").containsExactly("billing-trial-ending",
                "billing-payment-failed", "billing-ended");

        // WHEN the owner subscribes again
        STRIPE.requests.clear();
        assertThat(checkout("billing_team").statusCode()).as("status code of the second checkout").isEqualTo(201);

        // THEN the same customer is used, without a second trial
        assertThat(STRIPE.paths()).as("requests to Stripe").containsExactly("POST /v1/checkout/sessions");
        assertThat(STRIPE.form("/v1/checkout/sessions")).as("second checkout session")
                .containsEntry("customer", customer())
                .doesNotContainKey("subscription_data[trial_period_days]");
    }

    @Nested
    class EarlyAccess {

        private final YearMonth lastMonth = YearMonth.now(ZoneOffset.UTC).minusMonths(1);

        private void recordEvents(final String environment, final long events) {
            jdbc.update("""
                    INSERT INTO usage_daily (organization_id, site_id, environment, day, kind,
                        billable_events, duplicate_events, rejected_events, reason)
                    VALUES (?, ?, ?, ?, 'adjustment', ?, 0, 0, 'Test usage')
                    """, organization, UUID.randomUUID(), environment, lastMonth.atDay(10), events);
        }

        private String variable(final String name) {
            return jdbc.queryForObject("""
                    SELECT payload->'variables'->>? FROM jobs WHERE type = 'email' AND payload->>'to' = ?
                        AND payload->>'template' = 'billing-early-access-ending'
                    """, String.class, name, ownerEmail);
        }

        @Test
        void shouldTellTheOwnersOnceWhenEarlyAccessEndsWithLastMonthsEventsAndAPlanThatFits() {
            // GIVEN an organization on early access that recorded 250,000 events in production last month
            assertThat(subscriptions.onEarlyAccess()).as("organizations on early access")
                    .contains(organization);
            recordEvents("production", 250_000);
            recordEvents("staging", 9_000_000);
            final LocalDate endsOn = LocalDate.of(2099, 3, 1);

            // WHEN the end is announced, and the job runs again
            earlyAccessEnding.notifyOwners(organization, endsOn, subscriptions.plans(), lastMonth);
            earlyAccessEnding.notifyOwners(organization, endsOn, subscriptions.plans(), lastMonth);

            // THEN the owner gets one email with the day, the production events, a plan and the discount
            assertThat(emails()).as("emails").containsExactly("billing-early-access-ending");
            assertThat(variable("ends_on")).as("day").isEqualTo("1 March 2099");
            assertThat(variable("events")).as("events").isEqualTo("250,000");
            assertThat(variable("plan_advice")).as("plan").startsWith("The plan that fits it is ");
            assertThat(variable("offer")).as("offer").contains("discounted");
            assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM notifications WHERE organization_id = ? AND kind = 'billing_early_access_ending'
                    """, Integer.class, organization)).as("notifications in the app").isEqualTo(1);
        }

        @Test
        void shouldNameTheSmallestPlanThatCoversTheEventsOrTheLargest() {
            // GIVEN
            final List<Plan> plans = List.of(
                    new Plan("small", "Small", Map.of(Feature.EVENTS,
                            Allowance.of(10_000))),
                    new Plan("unlimited", "Unlimited", Map.of(Feature.EVENTS,
                            Allowance.UNLIMITED)),
                    new Plan("large", "Large", Map.of(Feature.EVENTS,
                            Allowance.of(1_000_000))));

            // WHEN / THEN
            assertThat(EarlyAccessEnding.fitting(plans, 0)).as("no events").get()
                    .extracting(Plan::id).isEqualTo("small");
            assertThat(EarlyAccessEnding.fitting(plans, 10_001)).as("above the small allowance").get()
                    .extracting(Plan::id).isEqualTo("large");
            assertThat(EarlyAccessEnding.fitting(plans, 5_000_000)).as("above every allowance").get()
                    .extracting(Plan::id).isEqualTo("large");
            assertThat(EarlyAccessEnding.fitting(List.of(plans.get(1)), 5)).as("no limited plan").isEmpty();
        }

        @Test
        void shouldApplyTheEarlyAccessCouponOnlyWhileTheOrganizationIsOnEarlyAccess() throws Exception {
            // GIVEN an organization that is no longer on early access
            subscriptions.change(organization, "billing_business");

            // WHEN the owner opens checkout
            assertThat(checkout("billing_team").statusCode()).as("status code of checkout").isEqualTo(201);

            // THEN no coupon is applied
            assertThat(STRIPE.form("/v1/checkout/sessions")).as("checkout session")
                    .doesNotContainKey("discounts[0][coupon]");
        }
    }

    private static Map<String, Object> invoice(final String subscription, final int attempt) {
        return Map.of("id", "in_" + UUID.randomUUID().toString().replace("-", ""), "object", "invoice",
                "attempt_count", attempt,
                "parent", Map.of("type", "subscription_details", "subscription_details",
                        Map.of("subscription", subscription)));
    }

    @Nested
    class Webhook {

        @Test
        void shouldRefuseEventsWithoutAValidRecentSignature() throws Exception {
            // GIVEN
            final String body = event("customer.subscription.updated", Map.of("id", "sub_unsigned"));
            final byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            final long now = Instant.now().getEpochSecond();

            // WHEN
            final List<Integer> statuses = List.of(
                    webhook(body, StripeSignature.header(now, bytes, "whsec_another_secret")).statusCode(),
                    webhook(body, StripeSignature.header(now - 600, bytes, SECRET)).statusCode(),
                    webhook(body, StripeSignature.header(now, (body + " ").getBytes(StandardCharsets.UTF_8), SECRET))
                            .statusCode(),
                    webhook(body, "t=" + now).statusCode(),
                    webhook(body, "garbage").statusCode());

            // THEN
            assertThat(statuses).as("status codes").containsOnly(400);
            assertThat(STRIPE.paths()).as("requests to Stripe").isEmpty();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM stripe_events WHERE id = ?", Long.class,
                    JSON.readTree(body).get("id").asString())).as("recorded events").isZero();
        }

        @Test
        void shouldAcknowledgeButIgnoreEventsOfOtherTypesAndOfUnknownCustomers() throws Exception {
            // GIVEN a subscription of a customer that is no organization's
            STRIPE.subscription("sub_stranger", "cus_stranger", "active", "price_team", null, null, false);

            // WHEN
            final HttpResponse<String> other = webhook(event("charge.refunded", Map.of("id", "ch_1")), null);
            final HttpResponse<String> stranger = webhook(event("customer.subscription.updated",
                    Map.of("id", "sub_stranger")), null);

            // THEN
            assertThat(other.statusCode()).as("status code of another type").isEqualTo(200);
            assertThat(json(other).get("received").asBoolean()).isTrue();
            assertThat(stranger.statusCode()).as("status code of an unknown customer's").isEqualTo(200);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM billing_subscriptions WHERE stripe_subscription_id = ?",
                    Long.class, "sub_stranger")).as("stored subscriptions").isZero();
        }

        @Test
        void shouldKeepTheLiveSubscriptionWhenAnOlderOneOfTheCustomerEnds() throws Exception {
            // GIVEN a live subscription that replaced an older one
            assertThat(checkout("billing_team").statusCode()).isEqualTo(201);
            STRIPE.subscription("sub_new", customer(), "active", "price_business", null, null, false);
            webhook(event("customer.subscription.created", Map.of("id", "sub_new")), null);

            // WHEN Stripe reports the older subscription as ended
            STRIPE.subscription("sub_old", customer(), "canceled", "price_team", null, null, false);
            final int status = webhook(event("customer.subscription.deleted", Map.of("id", "sub_old")), null)
                    .statusCode();

            // THEN
            assertThat(status).isEqualTo(200);
            final JsonNode state = billing();
            assertThat(state.get("status").asString()).as("status").isEqualTo("active");
            assertThat(state.get("plan").get("id").asString()).as("plan").isEqualTo("billing_business");
        }

        @Test
        void shouldHandleTheEventAgainWhenStripeFailedTheFirstTime() throws Exception {
            // GIVEN a customer, and Stripe failing to answer for the subscription
            assertThat(checkout("billing_team").statusCode()).isEqualTo(201);
            final String body = event("customer.subscription.created", Map.of("id", "sub_flaky"));

            // WHEN the event arrives while Stripe fails, and again once it answers
            final int first = webhook(body, null).statusCode();
            STRIPE.subscription("sub_flaky", customer(), "active", "price_team", null, null, false);
            final int second = webhook(body, null).statusCode();

            // THEN the first delivery is refused so Stripe retries, and the retry is handled
            assertThat(first).as("status code while Stripe fails").isEqualTo(503);
            assertThat(second).as("status code of the retry").isEqualTo(200);
            assertThat(billing().get("plan").get("id").asString()).as("plan").isEqualTo("billing_team");
        }
    }

    @Nested
    class Invoices {

        @Test
        void shouldListTheCustomersInvoicesWithStripesLinksOnly() throws Exception {
            // GIVEN an organization without a customer
            final String path = "/api/v1/organizations/" + organization + "/billing/invoices";
            final HttpResponse<String> none = send("GET", path, owner, null);
            assertThat(none.statusCode()).as("status code without a customer").isEqualTo(200);
            assertThat(json(none).get("data")).as("invoices without a customer").isEmpty();
            assertThat(STRIPE.paths()).as("requests to Stripe without a customer").isEmpty();

            // GIVEN a customer with two invoices, one of them with a link that is not Stripe's
            checkout("billing_team");
            STRIPE.invoices = """
                    {"object":"list","data":[
                     {"id":"in_2","number":"A-0002","status":"open","created":1798761600,"total":5950,"currency":"eur",
                      "hosted_invoice_url":"https://invoice.stripe.com/i/2","invoice_pdf":"https://evil.example/2.pdf"},
                     {"id":"in_1","number":null,"status":"draft","created":1796083200,"total":0,"currency":"eur",
                      "hosted_invoice_url":null,"invoice_pdf":null}]}
                    """;

            // WHEN
            final HttpResponse<String> response = send("GET", path, owner, null);

            // THEN
            assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(200);
            final JsonNode first = json(response).get("data").get(0);
            assertThat(first.get("id").asString()).isEqualTo("in_2");
            assertThat(first.get("number").asString()).isEqualTo("A-0002");
            assertThat(first.get("status").asString()).isEqualTo("open");
            assertThat(first.get("created_at").asString()).isEqualTo("2027-01-01T00:00:00Z");
            assertThat(first.get("total").asLong()).isEqualTo(5950);
            assertThat(first.get("hosted_invoice_url").asString()).isEqualTo("https://invoice.stripe.com/i/2");
            assertThat(first.get("pdf_url").isNull()).as("a link that is not Stripe's").isTrue();
            assertThat(json(response).get("data").get(1).get("number").isNull()).as("a draft's number").isTrue();
            assertThat(STRIPE.form("/v1/invoices")).containsEntry("customer", customer()).containsEntry("limit", "24");
        }

        @Test
        void shouldDescribeEveryPlanWithItsEntitlements() throws Exception {
            // WHEN
            final JsonNode plans = billing().get("plans");

            // THEN
            final JsonNode team = plans.get(0).get("entitlements");
            assertThat(team.get("events").get("included").asBoolean()).isTrue();
            assertThat(team.get("events").get("limit").asLong()).isEqualTo(1_000_000L);
            assertThat(team.get("non_production_events").get("included").asBoolean()).as("not included").isFalse();
            assertThat(team.get("non_production_events").get("limit").isNull()).isTrue();
            assertThat(plans.get(1).get("entitlements").get("events").get("limit").asLong()).isEqualTo(10_000_000L);
        }
    }

    @Nested
    class PublicPlans {

        @Test
        void shouldListTheDefaultPlanThenThePlansCheckoutOffersToAnyone() throws Exception {
            // GIVEN a caller without a token
            final HttpRequest request = HttpRequest.newBuilder(
                    URI.create("http://localhost:" + port + "/api/v1/public/plans")).GET().build();

            // WHEN
            final HttpResponse<String> response;
            try (HttpClient client = HttpClient.newHttpClient()) {
                response = client.send(request, HttpResponse.BodyHandlers.ofString());
            }

            // THEN
            assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(200);
            final List<String> ids = new ArrayList<>();
            json(response).get("data").forEach(plan -> ids.add(plan.get("id").asString()));
            assertThat(ids).as("plan ids").doesNotHaveDuplicates().endsWith("billing_team", "billing_business");
            assertThat(ids.getFirst()).as("the plan new organizations get comes first")
                    .isEqualTo(billing().get("plan").get("id").asString());
            assertThat(STRIPE.paths()).as("requests to Stripe").isEmpty();
        }

        @Test
        void shouldListADefaultPlanThatCheckoutAlsoOffersOnce() throws Exception {
            // GIVEN the plan new organizations get is also offered by checkout
            final String before = jdbc.queryForObject("SELECT id FROM plans WHERE is_default", String.class);
            try {
                jdbc.update("UPDATE plans SET is_default = false WHERE is_default");
                jdbc.update("UPDATE plans SET is_default = true WHERE id = 'billing_business'");

                // WHEN
                final HttpResponse<String> response = send("GET", "/api/v1/public/plans", owner, null);

                // THEN
                assertThat(response.statusCode()).as("status code (%s)", response.body()).isEqualTo(200);
                final List<String> ids = new ArrayList<>();
                json(response).get("data").forEach(plan -> ids.add(plan.get("id").asString()));
                assertThat(ids).as("plan ids").containsExactly("billing_business", "billing_team");
            } finally {
                jdbc.update("UPDATE plans SET is_default = false WHERE is_default");
                jdbc.update("UPDATE plans SET is_default = true WHERE id = ?", before);
            }
        }
    }

    @Nested
    class Sessions {

        @Test
        void shouldOpenThePortalOnlyForAnOrganizationWithACustomer() throws Exception {
            // WHEN there is no customer yet
            final HttpResponse<String> without = send("POST", "/api/v1/organizations/" + organization
                    + "/billing/portal", owner, null);

            // THEN
            assertThat(without.statusCode()).as("status code without a customer").isEqualTo(409);
            assertThat(json(without).get("code").asString()).isEqualTo("conflict");

            // WHEN there is one
            checkout("billing_team");
            final HttpResponse<String> with = send("POST", "/api/v1/organizations/" + organization
                    + "/billing/portal", owner, null);

            // THEN
            assertThat(with.statusCode()).as("status code with a customer (%s)", with.body()).isEqualTo(201);
            assertThat(json(with).get("url").asString()).startsWith("https://billing.stripe.test/");
            assertThat(STRIPE.form("/v1/billing_portal/sessions")).containsEntry("customer", customer())
                    .containsEntry("return_url", "http://localhost:3000/billing");
        }

        @Test
        void shouldRefuseCheckoutForAPlanThatCannotBeBoughtOrWithALiveSubscription() throws Exception {
            // WHEN a plan without a price is asked for
            final HttpResponse<String> unknown = checkout("billing_unknown");

            // THEN
            assertThat(unknown.statusCode()).as("status code of an unknown plan").isEqualTo(422);
            assertThat(json(unknown).get("errors").get(0).get("pointer").asString()).isEqualTo("/plan_id");

            // GIVEN a live subscription
            checkout("billing_team");
            STRIPE.subscription("sub_live", customer(), "active", "price_team", null, null, false);
            webhook(event("customer.subscription.created", Map.of("id", "sub_live")), null);

            // WHEN
            final HttpResponse<String> again = checkout("billing_business");

            // THEN
            assertThat(again.statusCode()).as("status code with a live subscription").isEqualTo(409);
        }
    }

    /** Stands in for Stripe's API: records requests, creates customers and sessions, serves subscriptions. */
    private static final class StripeStub {

        private final HttpServer server;

        private final Map<String, String> subscriptions = new ConcurrentHashMap<>();

        private final List<Recorded> requests = Collections.synchronizedList(new ArrayList<>());

        private final AtomicInteger ids = new AtomicInteger();

        /** The answer to the invoice list. */
        private volatile String invoices = "{\"object\":\"list\",\"data\":[]}";

        private record Recorded(String method, String path, Map<String, String> form) {
        }

        StripeStub() {
            try {
                server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            } catch (final IOException exception) {
                throw new UncheckedIOException(exception);
            }
            server.createContext("/", exchange -> {
                final String path = exchange.getRequestURI().getPath();
                final String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                final boolean authorized = "Bearer sk_test_billing".equals(
                        exchange.getRequestHeaders().getFirst("Authorization"))
                        && StripeClient.API_VERSION.equals(exchange.getRequestHeaders().getFirst("Stripe-Version"));
                requests.add(new Recorded(exchange.getRequestMethod(), path,
                        parseForm(exchange.getRequestURI().getRawQuery() != null
                                ? exchange.getRequestURI().getRawQuery() : body)));
                final int id = ids.incrementAndGet();
                int status = 200;
                final String response;
                if (!authorized) {
                    status = 401;
                    response = "{\"error\":{\"type\":\"invalid_request_error\"}}";
                } else if (path.equals("/v1/customers")) {
                    response = "{\"id\":\"cus_test" + id + "\",\"object\":\"customer\"}";
                } else if (path.equals("/v1/checkout/sessions")) {
                    response = "{\"id\":\"cs_test" + id + "\",\"url\":\"https://checkout.stripe.test/cs_test" + id
                            + "\"}";
                } else if (path.equals("/v1/invoices")) {
                    response = invoices;
                } else if (path.equals("/v1/billing_portal/sessions")) {
                    response = "{\"id\":\"bps_" + id + "\",\"url\":\"https://billing.stripe.test/p/" + id + "\"}";
                } else if (path.startsWith("/v1/subscriptions/")
                        && subscriptions.containsKey(path.substring("/v1/subscriptions/".length()))) {
                    response = subscriptions.get(path.substring("/v1/subscriptions/".length()));
                } else {
                    status = path.startsWith("/v1/subscriptions/") ? 500 : 404;
                    response = "{\"error\":{\"type\":\"api_error\"}}";
                }
                final byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, bytes.length);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(bytes);
                }
            });
            server.start();
        }

        String url() {
            return "http://127.0.0.1:" + server.getAddress().getPort();
        }

        void stop() {
            server.stop(0);
        }

        /** Sets a subscription as Stripe would return it with API version 2025-03-31. */
        void subscription(final String id, final String customer, final String status, final String price,
                final @Nullable Instant trialEnd, final @Nullable Instant periodEnd, final boolean cancelAtPeriodEnd) {
            final Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", "si_" + id);
            item.put("price", Map.of("id", price, "object", "price"));
            item.put("current_period_end", periodEnd == null ? null : periodEnd.getEpochSecond());
            final Map<String, Object> subscription = new LinkedHashMap<>();
            subscription.put("id", id);
            subscription.put("object", "subscription");
            subscription.put("customer", customer);
            subscription.put("status", status);
            subscription.put("trial_end", trialEnd == null ? null : trialEnd.getEpochSecond());
            subscription.put("cancel_at_period_end", cancelAtPeriodEnd);
            subscription.put("items", Map.of("object", "list", "data", List.of(item)));
            subscriptions.put(id, JSON.writeValueAsString(subscription));
        }

        /** The form of the last request to a path. */
        Map<String, String> form(final String path) {
            synchronized (requests) {
                for (int index = requests.size() - 1; index >= 0; index--) {
                    if (requests.get(index).path().equals(path)) {
                        return requests.get(index).form();
                    }
                }
            }
            throw new AssertionError("Stripe got no request to " + path);
        }

        List<String> paths() {
            synchronized (requests) {
                return requests.stream().map(request -> request.method() + " " + request.path()).toList();
            }
        }

        private static Map<String, String> parseForm(final String body) {
            final Map<String, String> form = new LinkedHashMap<>();
            if (body.isEmpty()) {
                return form;
            }
            for (final String pair : body.split("&")) {
                final int equals = pair.indexOf('=');
                form.put(URLDecoder.decode(equals < 0 ? pair : pair.substring(0, equals), StandardCharsets.UTF_8),
                        equals < 0 ? "" : URLDecoder.decode(pair.substring(equals + 1), StandardCharsets.UTF_8));
            }
            return form;
        }
    }
}
