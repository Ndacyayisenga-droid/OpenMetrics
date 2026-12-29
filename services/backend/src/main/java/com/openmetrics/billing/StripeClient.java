package com.openmetrics.billing;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Calls Stripe's API (https://docs.stripe.com/api) with the secret key: customers, Checkout and customer portal
 * sessions, and subscriptions. Requests pin {@link #API_VERSION}, so the responses have the fields read here whatever
 * the account's default version is. Every failure, including a Stripe error, is a {@link BillingUnavailableException}.
 */
@Component
class StripeClient {

    /** The Stripe API version the requests use and the parsing expects. */
    static final String API_VERSION = "2025-03-31.basil";

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final BillingProperties properties;

    private final RestClient restClient;

    StripeClient(final BillingProperties properties) {
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        final SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(properties.timeout());
        requestFactory.setReadTimeout(properties.timeout());
        this.restClient = RestClient.builder()
                .requestFactory(requestFactory)
                .baseUrl(properties.stripeApiUrl().toString())
                .defaultHeaders(headers -> {
                    if (properties.stripeSecretKey() != null) {
                        headers.setBearerAuth(properties.stripeSecretKey());
                    }
                    headers.set("Stripe-Version", API_VERSION);
                })
                .build();
    }

    /**
     * Creates the Stripe customer of an organization. The idempotency key makes concurrent first checkouts of the
     * organization get the same customer.
     *
     * @param organizationId the organization
     * @param name the organization's name, which Checkout may replace with the billing name
     * @return the customer's id
     */
    String createCustomer(final UUID organizationId, final String name) {
        final MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("name", name);
        form.add("metadata[organization_id]", organizationId.toString());
        return text(post("/v1/customers", form, "customer-" + organizationId), "id");
    }

    /**
     * Creates a Checkout session for a subscription to a price, with Stripe Tax, the billing address and tax ID
     * collected by Stripe.
     *
     * @param customerId the customer
     * @param priceId the price
     * @param trialDays the trial's days, or 0 for none
     * @param coupon the Stripe coupon to apply, or null for none
     * @param organizationId the organization, as the session's reference and the subscription's metadata
     * @return the session's address
     */
    String createCheckoutSession(final String customerId, final String priceId, final int trialDays,
            final @Nullable String coupon, final UUID organizationId) {
        final MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("mode", "subscription");
        form.add("customer", customerId);
        form.add("client_reference_id", organizationId.toString());
        form.add("line_items[0][price]", priceId);
        form.add("line_items[0][quantity]", "1");
        form.add("success_url", properties.link("/billing?checkout=success"));
        form.add("cancel_url", properties.link("/billing?checkout=cancelled"));
        form.add("automatic_tax[enabled]", "true");
        form.add("tax_id_collection[enabled]", "true");
        form.add("billing_address_collection", "required");
        form.add("customer_update[address]", "auto");
        form.add("customer_update[name]", "auto");
        form.add("subscription_data[metadata][organization_id]", organizationId.toString());
        if (trialDays > 0) {
            form.add("subscription_data[trial_period_days]", Integer.toString(trialDays));
        }
        if (coupon != null) {
            form.add("discounts[0][coupon]", coupon);
        }
        return text(post("/v1/checkout/sessions", form, null), "url");
    }

    /**
     * Creates a customer portal session.
     *
     * @param customerId the customer
     * @return the session's address
     */
    String createPortalSession(final String customerId) {
        final MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("customer", customerId);
        form.add("return_url", properties.link("/billing"));
        return text(post("/v1/billing_portal/sessions", form, null), "url");
    }

    /**
     * Fetches a subscription's current state.
     *
     * @param subscriptionId the subscription
     * @return its state
     */
    StripeSubscription subscription(final String subscriptionId) {
        final JsonNode subscription;
        try {
            subscription = parse(restClient.get().uri("/v1/subscriptions/{id}", subscriptionId).retrieve()
                    .body(String.class));
        } catch (final RestClientException exception) {
            throw new BillingUnavailableException("Stripe could not be asked for the subscription.", exception);
        }
        return subscription(subscription);
    }

    /** The most invoices {@link #invoices} returns. */
    static final int MAX_INVOICES = 24;

    /**
     * Fetches a customer's most recent invoices, newest first.
     *
     * @param customerId the customer
     * @return at most {@link #MAX_INVOICES} invoices
     */
    List<StripeInvoice> invoices(final String customerId) {
        final JsonNode list;
        try {
            list = parse(restClient.get().uri("/v1/invoices?customer={customer}&limit={limit}", customerId,
                    MAX_INVOICES).retrieve().body(String.class));
        } catch (final RestClientException exception) {
            throw new BillingUnavailableException("Stripe could not be asked for the invoices.", exception);
        }
        final List<StripeInvoice> invoices = new ArrayList<>();
        for (final JsonNode invoice : list.path("data")) {
            invoices.add(invoice(invoice));
        }
        return List.copyOf(invoices.subList(0, Math.min(invoices.size(), MAX_INVOICES)));
    }

    /**
     * Reads an invoice object.
     *
     * @param invoice the invoice object
     * @return the parts the list shows
     */
    static StripeInvoice invoice(final JsonNode invoice) {
        return new StripeInvoice(text(invoice, "id"), optionalText(invoice, "number"), text(invoice, "status"),
                Objects.requireNonNullElse(instant(invoice.path("created")), Instant.EPOCH),
                invoice.path("total").asLong(0), text(invoice, "currency"),
                optionalText(invoice, "hosted_invoice_url"), optionalText(invoice, "invoice_pdf"));
    }

    private static @Nullable String optionalText(final JsonNode node, final String field) {
        final JsonNode value = node.path(field);
        return value.isString() && !value.asString().isEmpty() ? value.asString() : null;
    }

    /**
     * Reads a subscription object. The current period's end is on the items since API version 2025-03-31 and on the
     * subscription before.
     *
     * @param subscription the subscription object
     * @return its state
     */
    static StripeSubscription subscription(final JsonNode subscription) {
        final JsonNode item = subscription.path("items").path("data").path(0);
        final JsonNode periodEnd = item.path("current_period_end").isNumber() ? item.path("current_period_end")
                : subscription.path("current_period_end");
        final JsonNode customer = subscription.path("customer");
        return new StripeSubscription(text(subscription, "id"),
                customer.isObject() ? text(customer, "id") : customer.asString(""),
                text(subscription, "status"),
                item.path("price").path("id").isString() ? item.path("price").path("id").asString() : null,
                instant(subscription.path("trial_end")), instant(periodEnd),
                subscription.path("cancel_at_period_end").asBoolean(false));
    }

    private JsonNode post(final String path, final MultiValueMap<String, String> form,
            final @Nullable String idempotencyKey) {
        try {
            return parse(restClient.post().uri(path)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .headers(headers -> {
                        if (idempotencyKey != null) {
                            headers.set("Idempotency-Key", idempotencyKey);
                        }
                    })
                    .body(form)
                    .retrieve()
                    .body(String.class));
        } catch (final RestClientException exception) {
            throw new BillingUnavailableException("Stripe could not be reached or refused the request.", exception);
        }
    }

    private static JsonNode parse(final @Nullable String body) {
        try {
            return JSON.readTree(body == null ? "{}" : body);
        } catch (final JacksonException exception) {
            throw new BillingUnavailableException("Stripe answered with something that is not JSON.", exception);
        }
    }

    private static String text(final JsonNode node, final String field) {
        final JsonNode value = node.path(field);
        if (!value.isString() || value.asString().isEmpty()) {
            throw new BillingUnavailableException("Stripe's answer has no " + field + ".", null);
        }
        return value.asString();
    }

    private static @Nullable Instant instant(final JsonNode seconds) {
        return seconds.isNumber() ? Instant.ofEpochSecond(seconds.asLong()) : null;
    }
}
