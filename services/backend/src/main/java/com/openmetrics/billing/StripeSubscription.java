package com.openmetrics.billing;

import java.time.Instant;
import java.util.Objects;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * The parts of a Stripe subscription billing needs, as Stripe reports it now.
 *
 * @param id the subscription's id ({@code sub_...})
 * @param customerId its customer ({@code cus_...})
 * @param status Stripe's status, for example {@code active}
 * @param priceId the price of its first item, or null
 * @param trialEndsAt when its trial ends or ended, or null without one
 * @param currentPeriodEndsAt when the current period ends, or null
 * @param cancelAtPeriodEnd whether it ends at the end of the current period
 */
record StripeSubscription(String id, String customerId, String status, @Nullable String priceId,
        @Nullable Instant trialEndsAt, @Nullable Instant currentPeriodEndsAt, boolean cancelAtPeriodEnd) {

    /** The statuses in which the subscription's plan applies; past_due while Stripe retries a failed payment. */
    static final Set<String> LIVE = Set.of("trialing", "active", "past_due");

    /** The statuses in which the subscription is over and the organization returns to the default plan. */
    static final Set<String> ENDED = Set.of("canceled", "unpaid", "incomplete_expired", "paused");

    StripeSubscription {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(customerId, "customerId must not be null");
        Objects.requireNonNull(status, "status must not be null");
    }

    /** Whether its plan applies. */
    boolean live() {
        return LIVE.contains(status);
    }

    /** Whether it is over. */
    boolean ended() {
        return ENDED.contains(status);
    }
}
