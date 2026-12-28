package com.openmetrics.billing;

import com.openmetrics.FieldError;
import com.openmetrics.ValidationFailedException;
import com.openmetrics.mail.EmailTemplate;
import com.openmetrics.mail.Mailer;
import com.openmetrics.plans.Entitlements;
import com.openmetrics.plans.Plan;
import com.openmetrics.plans.Subscriptions;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Billing through Stripe (docs/ARCHITECTURE.md section 11.3, C6): the billing state, Checkout and customer portal
 * sessions, and Stripe's webhook events.
 *
 * <p>A webhook event is recorded and handled in one transaction, so it is handled once: a replay finds it recorded and
 * changes nothing, and a failure records nothing, so Stripe's retry handles it again. Subscription, checkout and invoice
 * events fetch the subscription from Stripe instead of trusting the event's copy, so the stored state is always Stripe's
 * latest, whatever order the events arrive in. While a subscription is {@code trialing}, {@code active} or
 * {@code past_due} (Stripe retrying a failed payment) the organization is on the plan of its price; once it is
 * {@code canceled}, {@code unpaid}, {@code incomplete_expired} or {@code paused} it returns to the default plan. The
 * owners are emailed on the first failed payment of an invoice and when a subscription ends.
 */
@Service
class StripeBilling {

    private static final Logger LOG = LoggerFactory.getLogger(StripeBilling.class);

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** The status of an organization without a subscription. */
    static final String NO_SUBSCRIPTION = "none";

    /**
     * The billing state of an organization.
     *
     * @param enabled whether the server bills through Stripe
     * @param plan the plan it is on
     * @param subscription its subscription as last reported by Stripe, or null
     * @param trialAvailable whether checkout would start with a trial
     * @param plans the plans checkout offers
     */
    record State(boolean enabled, Plan plan, BillingRepository.@Nullable Stored subscription, boolean trialAvailable,
            List<Plan> plans) {
    }

    private final BillingProperties properties;

    private final BillingRepository repository;

    private final StripeClient stripe;

    private final Entitlements entitlements;

    private final Subscriptions subscriptions;

    private final Mailer mailer;

    private final TransactionTemplate transactions;

    private final Clock clock;

    StripeBilling(final BillingProperties properties, final BillingRepository repository, final StripeClient stripe,
            final Entitlements entitlements, final Subscriptions subscriptions, final Mailer mailer,
            final PlatformTransactionManager transactionManager, final Clock clock) {
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.repository = Objects.requireNonNull(repository, "repository must not be null");
        this.stripe = Objects.requireNonNull(stripe, "stripe must not be null");
        this.entitlements = Objects.requireNonNull(entitlements, "entitlements must not be null");
        this.subscriptions = Objects.requireNonNull(subscriptions, "subscriptions must not be null");
        this.mailer = Objects.requireNonNull(mailer, "mailer must not be null");
        this.transactions = new TransactionTemplate(
                Objects.requireNonNull(transactionManager, "transactionManager must not be null"));
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * The organization's billing state.
     *
     * @param organizationId the organization
     * @return its state
     */
    State state(final UUID organizationId) {
        final Optional<BillingRepository.Customer> customer = repository.customer(organizationId);
        final List<Plan> plans = new ArrayList<>();
        if (properties.enabled()) {
            for (final String planId : properties.pricesByPlan().keySet()) {
                subscriptions.plan(planId).ifPresent(plans::add);
            }
        }
        return new State(properties.enabled(), entitlements.currentPlan(organizationId),
                repository.subscription(organizationId).orElse(null),
                properties.enabled() && trialAvailable(customer.orElse(null)), List.copyOf(plans));
    }

    /**
     * Creates a Checkout session for a plan, creating the organization's Stripe customer first if needed.
     *
     * @param organizationId the organization
     * @param planId the plan
     * @return the session's address
     * @throws BillingConflictException if billing is not enabled or the organization has a subscription
     * @throws ValidationFailedException if checkout does not offer the plan
     * @throws BillingUnavailableException if Stripe failed
     */
    String checkout(final UUID organizationId, final String planId) {
        requireEnabled();
        final String priceId = properties.pricesByPlan().get(planId);
        if (priceId == null || !subscriptions.exists(planId)) {
            throw new ValidationFailedException(new FieldError("/plan_id", "out_of_range",
                    "This plan cannot be bought. Choose one of the plans Billing & Usage offers."));
        }
        final Optional<BillingRepository.Stored> current = repository.subscription(organizationId);
        if (current.isPresent() && !StripeSubscription.ENDED.contains(current.get().status())) {
            throw new BillingConflictException(
                    "The organization already has a subscription. Change the plan in the billing portal.");
        }
        final BillingRepository.Customer customer = customer(organizationId);
        final int trialDays = trialAvailable(customer) ? properties.trialDays() : 0;
        return stripe.createCheckoutSession(customer.customerId(), priceId, trialDays, organizationId);
    }

    /**
     * Creates a customer portal session.
     *
     * @param organizationId the organization
     * @return the session's address
     * @throws BillingConflictException if billing is not enabled or the organization has no Stripe customer
     * @throws BillingUnavailableException if Stripe failed
     */
    String portal(final UUID organizationId) {
        requireEnabled();
        final BillingRepository.Customer customer = repository.customer(organizationId).orElseThrow(
                () -> new BillingConflictException("The organization has no subscription yet. Choose a plan first."));
        return stripe.createPortalSession(customer.customerId());
    }

    /**
     * The organization's most recent invoices, newest first; none if billing is off or it never had a customer.
     *
     * @param organizationId the organization
     * @return the invoices
     * @throws BillingUnavailableException if Stripe failed
     */
    List<StripeInvoice> invoices(final UUID organizationId) {
        if (!properties.enabled()) {
            return List.of();
        }
        return repository.customer(organizationId).map(customer -> stripe.invoices(customer.customerId()))
                .orElse(List.of());
    }

    /**
     * Handles a webhook request: checks its signature, then handles the event once.
     *
     * @param body the request body, as received
     * @param signature the {@code Stripe-Signature} header, or null
     * @return true if the event was handled now, false if it had been before
     * @throws BillingUnavailableException if billing is not enabled or Stripe failed (Stripe retries)
     * @throws InvalidSignatureException if the signature is not valid or the body is not an event
     */
    boolean receive(final byte[] body, final @Nullable String signature) {
        if (!properties.enabled()) {
            throw new BillingUnavailableException("Billing is not set up on this server.", null);
        }
        if (!StripeSignature.valid(body, signature, Objects.requireNonNull(properties.stripeWebhookSecret()),
                clock.instant(), properties.signatureTolerance())) {
            throw new InvalidSignatureException("The Stripe-Signature header is not a valid, recent signature.");
        }
        final JsonNode event;
        try {
            event = JSON.readTree(body);
        } catch (final JacksonException exception) {
            throw new InvalidSignatureException("The body is not a Stripe event.");
        }
        final String id = event.path("id").asString("");
        final String type = event.path("type").asString("");
        if (id.isEmpty() || type.isEmpty() || id.length() > 255 || type.length() > 100) {
            throw new InvalidSignatureException("The body is not a Stripe event.");
        }
        final Boolean handled = transactions.execute(status -> {
            if (!repository.recordEvent(id, type)) {
                LOG.info("Stripe event {} ({}) was handled before", id, type);
                return false;
            }
            handle(type, event.path("data").path("object"));
            return true;
        });
        return Boolean.TRUE.equals(handled);
    }

    private void handle(final String type, final JsonNode object) {
        switch (type) {
            case "checkout.session.completed" -> {
                if (object.path("subscription").isString()) {
                    sync(object.path("subscription").asString());
                }
            }
            case "customer.subscription.created", "customer.subscription.updated", "customer.subscription.deleted",
                    "customer.subscription.paused", "customer.subscription.resumed",
                    "customer.subscription.trial_will_end" -> sync(object.path("id").asString(""));
            case "invoice.paid", "invoice.payment_succeeded" -> subscriptionOfInvoice(object).ifPresent(this::sync);
            case "invoice.payment_failed" -> {
                final Optional<UUID> organizationId = subscriptionOfInvoice(object).flatMap(this::sync);
                if (organizationId.isPresent() && object.path("attempt_count").asInt(1) <= 1) {
                    notifyOwners(organizationId.get(), EmailTemplate.BILLING_PAYMENT_FAILED, Map.of());
                }
            }
            default -> LOG.debug("Ignored Stripe event of type {}", type);
        }
    }

    /** The subscription of an invoice: {@code parent.subscription_details} since 2025-03-31, a field before. */
    private static Optional<String> subscriptionOfInvoice(final JsonNode invoice) {
        final JsonNode parent = invoice.path("parent").path("subscription_details").path("subscription");
        if (parent.isString()) {
            return Optional.of(parent.asString());
        }
        return invoice.path("subscription").isString() ? Optional.of(invoice.path("subscription").asString())
                : Optional.empty();
    }

    /**
     * Fetches a subscription from Stripe, stores its state and moves the organization to the plan it gives.
     *
     * @param subscriptionId the subscription
     * @return the organization, or empty if the subscription is not one of an organization's customers
     */
    private Optional<UUID> sync(final String subscriptionId) {
        if (subscriptionId.isEmpty()) {
            return Optional.empty();
        }
        final StripeSubscription subscription = stripe.subscription(subscriptionId);
        final Optional<UUID> found = repository.organizationOfCustomer(subscription.customerId());
        if (found.isEmpty()) {
            LOG.warn("Stripe subscription {} belongs to customer {}, which is no organization's", subscription.id(),
                    subscription.customerId());
            return Optional.empty();
        }
        final UUID organizationId = found.get();
        final Optional<BillingRepository.Stored> stored = repository.lockSubscription(organizationId);
        if (stored.isPresent() && !stored.get().subscriptionId().equals(subscription.id())
                && StripeSubscription.LIVE.contains(stored.get().status()) && !subscription.live()) {
            LOG.info("Ignored the state of Stripe subscription {}: organization {} has the live subscription {}",
                    subscription.id(), organizationId, stored.get().subscriptionId());
            return Optional.of(organizationId);
        }
        repository.saveSubscription(organizationId, subscription, clock.instant());
        if (subscription.trialEndsAt() != null) {
            repository.markTrialUsed(organizationId);
        }
        if (subscription.live()) {
            final Optional<String> planId = properties.planOfPrice(subscription.priceId());
            if (planId.isPresent() && subscriptions.exists(planId.get())) {
                subscriptions.change(organizationId, planId.get());
            } else {
                LOG.warn("Stripe subscription {} of organization {} has price {}, which no plan has (prices are "
                        + "set in openmetrics.billing.prices); the plan is unchanged", subscription.id(), organizationId,
                        subscription.priceId());
            }
        } else if (subscription.ended() && subscriptions.changeToDefault(organizationId)) {
            notifyOwners(organizationId, EmailTemplate.BILLING_ENDED,
                    Map.of("plan_name", entitlements.currentPlan(organizationId).name()));
        }
        return Optional.of(organizationId);
    }

    private BillingRepository.Customer customer(final UUID organizationId) {
        final Optional<BillingRepository.Customer> existing = repository.customer(organizationId);
        if (existing.isPresent()) {
            return existing.get();
        }
        final String customerId = stripe.createCustomer(organizationId, repository.organizationName(organizationId));
        return repository.saveCustomer(organizationId, customerId);
    }

    private boolean trialAvailable(final BillingRepository.@Nullable Customer customer) {
        return properties.trialDays() > 0 && (customer == null || !customer.trialUsed());
    }

    private void requireEnabled() {
        if (!properties.enabled()) {
            throw new BillingConflictException("Billing is not set up on this server.");
        }
    }

    private void notifyOwners(final UUID organizationId, final EmailTemplate template,
            final Map<String, String> extra) {
        final Map<String, String> variables = new HashMap<>(extra);
        variables.put("organization_name", repository.organizationName(organizationId));
        variables.put("billing_url", properties.link("/billing"));
        for (final String owner : repository.ownerEmails(organizationId)) {
            mailer.send(owner, template, variables);
        }
    }
}
