package com.openmetrics.billing;

import com.openmetrics.FieldError;
import com.openmetrics.ValidationFailedException;
import com.openmetrics.mail.EmailTemplate;
import com.openmetrics.mail.Language;
import com.openmetrics.notifications.Notice;
import com.openmetrics.notifications.NotificationKind;
import com.openmetrics.notifications.Notifications;
import com.openmetrics.plans.Entitlements;
import com.openmetrics.plans.Plan;
import com.openmetrics.plans.Subscriptions;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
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

    /** A day in the emails, such as 14 January 2027. */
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

    private final Notifications notifications;

    private final TransactionTemplate transactions;

    private final Clock clock;

    StripeBilling(final BillingProperties properties, final BillingRepository repository, final StripeClient stripe,
            final Entitlements entitlements, final Subscriptions subscriptions, final Notifications notifications,
            final PlatformTransactionManager transactionManager, final Clock clock) {
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.repository = Objects.requireNonNull(repository, "repository must not be null");
        this.stripe = Objects.requireNonNull(stripe, "stripe must not be null");
        this.entitlements = Objects.requireNonNull(entitlements, "entitlements must not be null");
        this.subscriptions = Objects.requireNonNull(subscriptions, "subscriptions must not be null");
        this.notifications = Objects.requireNonNull(notifications, "notifications must not be null");
        this.transactions = new TransactionTemplate(
                Objects.requireNonNull(transactionManager, "transactionManager must not be null"));
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * The plans anyone may see on the pricing page: the plan new organizations get, then the plans checkout offers
     * when this server bills through Stripe, each once.
     *
     * @return the plans, the default first
     */
    List<Plan> publicPlans() {
        final Map<String, Plan> plans = new LinkedHashMap<>();
        subscriptions.defaultPlanId().flatMap(subscriptions::plan).ifPresent(plan -> plans.put(plan.id(), plan));
        if (properties.enabled()) {
            for (final String planId : properties.pricesByPlan().keySet()) {
                subscriptions.plan(planId).ifPresent(plan -> plans.putIfAbsent(plan.id(), plan));
            }
        }
        return List.copyOf(plans.values());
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
        final @Nullable String coupon = entitlements.onEarlyAccess(organizationId) ? properties.earlyAccessCoupon()
                : null;
        return stripe.createCheckoutSession(customer.customerId(), priceId, trialDays, coupon, organizationId);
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
                    "customer.subscription.paused", "customer.subscription.resumed" ->
                    sync(object.path("id").asString(""));
            case "customer.subscription.trial_will_end" -> {
                final String subscriptionId = object.path("id").asString("");
                sync(subscriptionId).ifPresent(organizationId -> trialEnding(organizationId, subscriptionId));
            }
            case "invoice.paid", "invoice.payment_succeeded" -> subscriptionOfInvoice(object).ifPresent(this::sync);
            case "invoice.payment_failed" -> {
                final Optional<UUID> organizationId = subscriptionOfInvoice(object).flatMap(this::sync);
                if (organizationId.isPresent() && object.path("attempt_count").asInt(1) <= 1) {
                    notifyOwners(organizationId.get(), NotificationKind.BILLING_PAYMENT_FAILED,
                            EmailTemplate.BILLING_PAYMENT_FAILED, object.path("id").asString(""),
                            language -> new Wording(Map.of(),
                                    language.text("A payment of %s failed", "Eine Zahlung von %s ist fehlgeschlagen"),
                                    language.text("Check the payment method in the billing portal to keep the "
                                            + "subscription.", "Prüfen Sie die Zahlungsmethode im Abrechnungsportal, "
                                            + "um das Abonnement zu behalten.")));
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
            final String planName = entitlements.currentPlan(organizationId).name();
            notifyOwners(organizationId, NotificationKind.BILLING_ENDED, EmailTemplate.BILLING_ENDED,
                    subscription.id(), language -> new Wording(Map.of("plan_name", planName),
                            language.text("The subscription of %s has ended", "Das Abonnement von %s ist beendet"),
                            language.text("The organization is on the " + planName + " plan now. Its data is kept.",
                                    "Die Organisation nutzt jetzt den Tarif " + planName + ". Ihre Daten bleiben "
                                    + "erhalten.")));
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

    /** Tells the owners that the trial of a subscription that is still in its trial ends soon. */
    private void trialEnding(final UUID organizationId, final String subscriptionId) {
        repository.subscription(organizationId)
                .filter(stored -> stored.subscriptionId().equals(subscriptionId) && "trialing".equals(stored.status()))
                .ifPresent(stored -> {
                    final Instant endsAt = Objects.requireNonNull(stored.trialEndsAt());
                    notifyOwners(organizationId, NotificationKind.BILLING_TRIAL_ENDING,
                            EmailTemplate.BILLING_TRIAL_ENDING, subscriptionId + ":" + endsAt, language -> {
                                final String day = language.day(endsAt.atZone(ZoneOffset.UTC));
                                return new Wording(Map.of("trial_ends", day),
                                        language.text("The trial of %s ends on " + day,
                                                "Der Testzeitraum von %s endet am " + day),
                                        language.text("Add a payment method to keep the plan; without one, the "
                                                + "organization returns to the free plan and its data is kept.",
                                                "Hinterlegen Sie eine Zahlungsmethode, um den Tarif zu behalten; "
                                                + "ohne sie wechselt die Organisation in den kostenlosen Tarif und "
                                                + "ihre Daten bleiben erhalten."));
                            });
                });
    }

    /**
     * What a billing notification says in one language.
     *
     * @param extra the email variables besides the organization's name and the billing link
     * @param title the title, with {@code %s} for the organization's name
     * @param body the text
     */
    private record Wording(Map<String, String> extra, String title, String body) {
    }

    /**
     * Notifies the owners of an organization (notifications module), each in their language.
     *
     * @param cause identifies the cause within the kind, such as an invoice's id
     * @param wording what the notification says in a language
     */
    private void notifyOwners(final UUID organizationId, final NotificationKind kind, final EmailTemplate template,
            final String cause, final Function<Language, Wording> wording) {
        final String name = repository.organizationName(organizationId);
        notifications.sendToOwners(Notice.localized(kind, organizationId, "/billing",
                kind.key() + ":" + organizationId + ":" + cause, language -> {
                    final Wording words = wording.apply(language);
                    final Map<String, String> variables = new HashMap<>(words.extra());
                    variables.put("organization_name", name);
                    variables.put("billing_url", properties.link("/billing"));
                    return new Notice.Content(words.title().formatted(name), words.body(), variables);
                }).withEmail(template));
    }
}
