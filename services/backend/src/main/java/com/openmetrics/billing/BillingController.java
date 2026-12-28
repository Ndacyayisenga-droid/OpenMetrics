package com.openmetrics.billing;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.api.BillingApi;
import com.openmetrics.api.model.Billing;
import com.openmetrics.api.model.BillingPlan;
import com.openmetrics.api.model.BillingRedirect;
import com.openmetrics.api.model.CheckoutCreate;
import com.openmetrics.api.model.Entitlement;
import com.openmetrics.api.model.Invoice;
import com.openmetrics.api.model.InvoiceList;
import com.openmetrics.api.model.PlanEntitlements;
import com.openmetrics.api.model.PlanList;
import com.openmetrics.api.model.StripeEventReceived;
import com.openmetrics.identity.UserProfiles;
import com.openmetrics.organizations.Authorization;
import com.openmetrics.organizations.Membership;
import com.openmetrics.organizations.OrganizationRole;
import com.openmetrics.plans.Allowance;
import com.openmetrics.plans.Feature;
import com.openmetrics.plans.Plan;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Billing endpoints ({@link BillingApi}): the billing state for every member, Checkout and customer portal sessions
 * for owners, and Stripe's webhook ({@code POST /api/v1/public/billing/stripe-events}), authorized by its signature.
 */
@RestController
@OnlyInRoles(Role.APP)
class BillingController implements BillingApi {

    private final UserProfiles userProfiles;

    private final Authorization authorization;

    private final StripeBilling billing;

    private final HttpServletRequest request;

    BillingController(final UserProfiles userProfiles, final Authorization authorization, final StripeBilling billing,
            final HttpServletRequest request) {
        this.userProfiles = Objects.requireNonNull(userProfiles, "userProfiles must not be null");
        this.authorization = Objects.requireNonNull(authorization, "authorization must not be null");
        this.billing = Objects.requireNonNull(billing, "billing must not be null");
        this.request = Objects.requireNonNull(request, "request must not be null");
    }

    @Override
    public ResponseEntity<Billing> getBilling(final UUID organizationId) {
        final Membership membership =
                authorization.authorize(userProfiles.current().id(), organizationId, OrganizationRole::canReadSite);
        final StripeBilling.State state = billing.state(membership.organizationId());
        final BillingRepository.@Nullable Stored subscription = state.subscription();
        return ResponseEntity.ok(new Billing(membership.organizationId(), state.enabled(), summary(state.plan()),
                Billing.StatusEnum.fromValue(subscription == null ? StripeBilling.NO_SUBSCRIPTION
                        : status(subscription.status())),
                time(subscription == null ? null : subscription.trialEndsAt()),
                time(subscription == null ? null : subscription.currentPeriodEndsAt()),
                subscription != null && subscription.cancelAtPeriodEnd(), state.trialAvailable(),
                state.enabled() && membership.role().canManageOrganization(),
                state.plans().stream().map(BillingController::summary).toList()));
    }

    @Override
    public ResponseEntity<PlanList> listPublicPlans() {
        return ResponseEntity.ok(new PlanList(billing.publicPlans().stream().map(BillingController::summary).toList()));
    }

    @Override
    public ResponseEntity<BillingRedirect> createCheckoutSession(final UUID organizationId,
            final CheckoutCreate checkoutCreate, final @Nullable String idempotencyKey) {
        final Membership membership = authorization.authorize(userProfiles.current().id(), organizationId,
                OrganizationRole::canManageOrganization);
        return ResponseEntity.status(HttpStatus.CREATED).body(new BillingRedirect(
                URI.create(billing.checkout(membership.organizationId(), checkoutCreate.planId()))));
    }

    @Override
    public ResponseEntity<BillingRedirect> createPortalSession(final UUID organizationId,
            final @Nullable String idempotencyKey) {
        final Membership membership = authorization.authorize(userProfiles.current().id(), organizationId,
                OrganizationRole::canManageOrganization);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new BillingRedirect(URI.create(billing.portal(membership.organizationId()))));
    }

    @Override
    public ResponseEntity<StripeEventReceived> receiveStripeEvent(final String stripeSignature,
            final Map<String, Object> requestBody) {
        final byte[] body = StripeEventBody.of(request);
        if (body == null) {
            throw new InvalidSignatureException("The body of the request was not kept.");
        }
        billing.receive(body, stripeSignature);
        return ResponseEntity.ok(new StripeEventReceived(true));
    }

    /** A status this version does not know (Stripe may add some) is shown as the closest known one. */
    static String status(final String status) {
        try {
            return Billing.StatusEnum.fromValue(status).getValue();
        } catch (final IllegalArgumentException exception) {
            return "incomplete";
        }
    }

    @Override
    public ResponseEntity<InvoiceList> listInvoices(final UUID organizationId) {
        final Membership membership = authorization.authorize(userProfiles.current().id(), organizationId,
                OrganizationRole::canManageOrganization);
        return ResponseEntity.ok(new InvoiceList(billing.invoices(membership.organizationId()).stream()
                .map(BillingController::invoice).toList()));
    }

    static Invoice invoice(final StripeInvoice invoice) {
        Invoice.StatusEnum status;
        try {
            status = Invoice.StatusEnum.fromValue(invoice.status());
        } catch (final IllegalArgumentException exception) {
            status = Invoice.StatusEnum.OPEN;
        }
        return new Invoice(invoice.id(), invoice.number(), status, invoice.createdAt().atOffset(ZoneOffset.UTC),
                invoice.total(), invoice.currency(), uri(invoice.hostedInvoiceUrl()), uri(invoice.pdfUrl()));
    }

    /** Only Stripe's own HTTPS addresses are passed on; anything else is left out. */
    private static @Nullable URI uri(final @Nullable String url) {
        if (url == null) {
            return null;
        }
        try {
            final URI uri = new URI(url);
            final String host = uri.getHost();
            return "https".equals(uri.getScheme()) && host != null
                    && (host.equals("stripe.com") || host.endsWith(".stripe.com")) ? uri : null;
        } catch (final URISyntaxException exception) {
            return null;
        }
    }

    static BillingPlan summary(final Plan plan) {
        return new BillingPlan(plan.id(), plan.name(), new PlanEntitlements(
                entitlement(plan, Feature.EVENTS), entitlement(plan, Feature.NON_PRODUCTION_EVENTS),
                entitlement(plan, Feature.TEAM_MEMBERS), entitlement(plan, Feature.API_KEYS),
                entitlement(plan, Feature.SHARED_LINKS), entitlement(plan, Feature.REQUIRE_MFA)));
    }

    private static Entitlement entitlement(final Plan plan, final Feature feature) {
        final Allowance allowance = plan.allowance(feature);
        return new Entitlement(allowance.included(), allowance.included() ? allowance.quantity() : null);
    }

    private static @Nullable OffsetDateTime time(final @Nullable Instant instant) {
        return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
    }
}
