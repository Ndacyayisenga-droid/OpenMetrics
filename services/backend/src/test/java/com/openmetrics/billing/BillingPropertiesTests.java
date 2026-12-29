package com.openmetrics.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** {@link BillingProperties} (when billing is enabled, the price list) and reading Stripe subscriptions. */
class BillingPropertiesTests {

    private static BillingProperties properties(final @Nullable String secretKey, final @Nullable String webhookSecret,
            final List<String> prices) {
        return new BillingProperties(URI.create("https://app.example.com/"), URI.create("https://api.stripe.com"),
                secretKey, webhookSecret, prices, 14, Duration.ofSeconds(10), Duration.ofMinutes(5),
                Duration.ofDays(30), Duration.ofHours(6), null, null, Duration.ofHours(1));
    }

    @Test
    void shouldBillOnlyWithTheKeysAndAtLeastOnePrice() {
        assertThat(properties("sk_test_1", "whsec_1", List.of("team:price_1")).enabled()).as("all set").isTrue();
        assertThat(properties(null, "whsec_1", List.of("team:price_1")).enabled()).as("no key").isFalse();
        assertThat(properties("sk_test_1", " ", List.of("team:price_1")).enabled()).as("blank secret").isFalse();
        assertThat(properties("sk_test_1", "whsec_1", List.of()).enabled()).as("no prices").isFalse();
        assertThat(properties("sk_test_1", "whsec_1", List.of("")).enabled()).as("an unset variable").isFalse();
    }

    @Test
    void shouldMapPlansToPricesInTheConfiguredOrder() {
        // GIVEN
        final BillingProperties properties = properties("sk_test_1", "whsec_1",
                List.of("team:price_team", " business_plus:price_business ", "team:price_duplicate"));

        // THEN
        assertThat(properties.pricesByPlan()).containsExactly(Map.entry("team", "price_team"),
                Map.entry("business_plus", "price_business"));
        assertThat(properties.planOfPrice("price_business")).contains("business_plus");
        assertThat(properties.planOfPrice("price_unknown")).isEmpty();
        assertThat(properties.planOfPrice(null)).isEmpty();
        assertThat(properties.link("/billing")).isEqualTo("https://app.example.com/billing");
    }

    @Test
    void shouldRefuseAPriceListThatIsNotPlanIdColonPriceId() {
        assertThatThrownBy(() -> properties("sk", "whsec", List.of("team=price_1")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("openmetrics.billing.prices");
        assertThatThrownBy(() -> properties("sk", "whsec", List.of("Team:price_1")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldReadTheCurrentPeriodFromTheItemsOrFromOlderSubscriptions() {
        // GIVEN a subscription of API version 2025-03-31 and one of an older version, with an expanded customer
        final JsonMapper json = JsonMapper.builder().build();
        final StripeSubscription current = StripeClient.subscription(json.readTree("""
                {"id":"sub_1","customer":"cus_1","status":"active","trial_end":null,"cancel_at_period_end":true,
                 "items":{"data":[{"price":{"id":"price_1"},"current_period_end":1767225600}]}}
                """));
        final StripeSubscription older = StripeClient.subscription(json.readTree("""
                {"id":"sub_2","customer":{"id":"cus_2"},"status":"trialing","trial_end":1767225600,
                 "current_period_end":1767312000,"items":{"data":[{"price":{"id":"price_2"}}]}}
                """));

        // THEN
        assertThat(current).isEqualTo(new StripeSubscription("sub_1", "cus_1", "active", "price_1", null,
                Instant.ofEpochSecond(1_767_225_600L), true));
        assertThat(older).isEqualTo(new StripeSubscription("sub_2", "cus_2", "trialing", "price_2",
                Instant.ofEpochSecond(1_767_225_600L), Instant.ofEpochSecond(1_767_312_000L), false));
        assertThat(current.live()).isTrue();
        assertThat(new StripeSubscription("sub_3", "cus_3", "unpaid", null, null, null, false).ended()).isTrue();
        assertThat(new StripeSubscription("sub_4", "cus_4", "incomplete", null, null, null, false))
                .matches(subscription -> !subscription.live() && !subscription.ended(), "neither live nor ended");
    }
}
