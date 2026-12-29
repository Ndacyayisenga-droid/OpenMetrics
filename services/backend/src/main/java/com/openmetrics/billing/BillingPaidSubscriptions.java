package com.openmetrics.billing;

import com.openmetrics.organizations.PaidSubscriptions;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Answers from the stored Stripe subscription state (the webhook keeps it current): a subscription renews while it is
 * trialing, active or past due (Stripe still retrying a payment) and not set to end at the end of its period.
 */
@Component
class BillingPaidSubscriptions implements PaidSubscriptions {

    private static final Set<String> RENEWING = Set.of("trialing", "active", "past_due");

    private final BillingRepository repository;

    BillingPaidSubscriptions(final BillingRepository repository) {
        this.repository = Objects.requireNonNull(repository, "repository must not be null");
    }

    @Override
    public boolean renews(final UUID organizationId) {
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        return repository.subscription(organizationId)
                .filter(subscription -> RENEWING.contains(subscription.status()) && !subscription.cancelAtPeriodEnd())
                .isPresent();
    }
}
