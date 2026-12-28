package com.openmetrics.billing;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Reads and writes {@code billing_customers}, {@code billing_subscriptions} and {@code stripe_events}. */
@Repository
class BillingRepository {

    /**
     * An organization's Stripe customer.
     *
     * @param customerId the customer's id
     * @param trialUsed whether the organization had a trial
     */
    record Customer(String customerId, boolean trialUsed) {
    }

    /**
     * The stored state of an organization's subscription.
     *
     * @param subscriptionId the subscription's id
     * @param status Stripe's status
     * @param trialEndsAt when its trial ends, or null
     * @param currentPeriodEndsAt when the current period ends, or null
     * @param cancelAtPeriodEnd whether it ends then
     */
    record Stored(String subscriptionId, String status, @Nullable Instant trialEndsAt,
            @Nullable Instant currentPeriodEndsAt, boolean cancelAtPeriodEnd) {
    }

    private final JdbcTemplate jdbc;

    BillingRepository(final JdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
    }

    Optional<Customer> customer(final UUID organizationId) {
        return jdbc.query("SELECT stripe_customer_id, trial_used FROM billing_customers WHERE organization_id = ?",
                (row, number) -> new Customer(row.getString(1), row.getBoolean(2)), organizationId).stream().findFirst();
    }

    /** Stores the organization's customer unless it has one; returns the one stored. */
    Customer saveCustomer(final UUID organizationId, final String customerId) {
        jdbc.update("""
                INSERT INTO billing_customers (organization_id, stripe_customer_id) VALUES (?, ?)
                ON CONFLICT (organization_id) DO NOTHING
                """, organizationId, customerId);
        return customer(organizationId).orElseThrow();
    }

    Optional<UUID> organizationOfCustomer(final String customerId) {
        return jdbc.queryForList("SELECT organization_id FROM billing_customers WHERE stripe_customer_id = ?",
                UUID.class, customerId).stream().findFirst();
    }

    void markTrialUsed(final UUID organizationId) {
        jdbc.update("UPDATE billing_customers SET trial_used = true WHERE organization_id = ?", organizationId);
    }

    /** The organization's subscription, locked until the transaction ends. */
    Optional<Stored> lockSubscription(final UUID organizationId) {
        jdbc.queryForList("SELECT organization_id FROM billing_customers WHERE organization_id = ? FOR UPDATE",
                UUID.class, organizationId);
        return subscription(organizationId);
    }

    Optional<Stored> subscription(final UUID organizationId) {
        return jdbc.query("""
                SELECT stripe_subscription_id, status, trial_ends_at, current_period_ends_at, cancel_at_period_end
                FROM billing_subscriptions WHERE organization_id = ?
                """, (row, number) -> new Stored(row.getString(1), row.getString(2), instant(row.getTimestamp(3)),
                instant(row.getTimestamp(4)), row.getBoolean(5)), organizationId).stream().findFirst();
    }

    void saveSubscription(final UUID organizationId, final StripeSubscription subscription, final Instant now) {
        jdbc.update("""
                INSERT INTO billing_subscriptions (organization_id, stripe_subscription_id, status, stripe_price_id,
                    trial_ends_at, current_period_ends_at, cancel_at_period_end, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (organization_id) DO UPDATE SET stripe_subscription_id = excluded.stripe_subscription_id,
                    status = excluded.status, stripe_price_id = excluded.stripe_price_id,
                    trial_ends_at = excluded.trial_ends_at, current_period_ends_at = excluded.current_period_ends_at,
                    cancel_at_period_end = excluded.cancel_at_period_end, updated_at = excluded.updated_at
                """, organizationId, subscription.id(), subscription.status(), subscription.priceId(),
                timestamp(subscription.trialEndsAt()), timestamp(subscription.currentPeriodEndsAt()),
                subscription.cancelAtPeriodEnd(), Timestamp.from(now));
    }

    /** Records a webhook event; false if it was recorded before. */
    boolean recordEvent(final String eventId, final String type) {
        return jdbc.update("INSERT INTO stripe_events (id, type) VALUES (?, ?) ON CONFLICT (id) DO NOTHING", eventId,
                type) == 1;
    }

    int deleteEventsBefore(final Instant before) {
        return jdbc.update("DELETE FROM stripe_events WHERE received_at < ?", Timestamp.from(before));
    }

    String organizationName(final UUID organizationId) {
        return jdbc.queryForList("SELECT name FROM organizations WHERE id = ?", String.class, organizationId).stream()
                .findFirst().orElse("Your organization");
    }

    List<String> ownerEmails(final UUID organizationId) {
        return jdbc.queryForList("""
                SELECT u.email FROM memberships m JOIN users u ON u.id = m.user_id
                WHERE m.organization_id = ? AND m.role = 'owner' AND u.email IS NOT NULL AND u.email <> ''
                ORDER BY u.email
                """, String.class, organizationId);
    }

    private static @Nullable Timestamp timestamp(final @Nullable Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }

    private static @Nullable Instant instant(final @Nullable Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }
}
