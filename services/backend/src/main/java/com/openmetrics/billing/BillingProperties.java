package com.openmetrics.billing;

import java.net.URI;
import java.time.Duration;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings of billing through Stripe, bound from {@code openmetrics.billing} ({@code OPENMETRICS_BILLING_...}). Billing
 * is enabled only when the secret key, the webhook signing secret and at least one price are set; a self-hosted server
 * leaves them out.
 *
 * @param appUrl the web app's address, where Stripe sends the owner back to and the emails link to
 * @param stripeApiUrl Stripe's API, replaced in tests
 * @param stripeSecretKey Stripe's secret API key ({@code sk_live_...} or {@code sk_test_...}), or null
 * @param stripeWebhookSecret the webhook endpoint's signing secret ({@code whsec_...}), or null
 * @param prices the plans checkout offers, each as {@code plan_id:stripe_price_id}, in this order
 * @param trialDays the days of the trial an organization gets with its first subscription, 0 for none
 * @param timeout the connect and read timeout of calls to Stripe
 * @param signatureTolerance how old a webhook signature may be
 * @param eventRetention how long the ids of handled webhook events are kept
 * @param cleanupInterval how often older event ids are deleted
 * @param earlyAccessEndsOn the day early access ends (ADR 022), or null while no end is announced; once set, the
 *     owners of every organization still on early access are told by email, once
 * @param earlyAccessCoupon the Stripe coupon checkout applies for an organization on early access, or null for none
 * @param noticeInterval how often the worker looks for early-access organizations whose owners were not told yet
 */
@ConfigurationProperties("openmetrics.billing")
record BillingProperties(
        @DefaultValue("http://localhost:3000") URI appUrl,
        @DefaultValue("https://api.stripe.com") URI stripeApiUrl,
        @Nullable String stripeSecretKey,
        @Nullable String stripeWebhookSecret,
        @DefaultValue List<String> prices,
        @DefaultValue("14") int trialDays,
        @DefaultValue("10s") Duration timeout,
        @DefaultValue("5m") Duration signatureTolerance,
        @DefaultValue("30d") Duration eventRetention,
        @DefaultValue("6h") Duration cleanupInterval,
        @Nullable LocalDate earlyAccessEndsOn,
        @Nullable String earlyAccessCoupon,
        @DefaultValue("1h") Duration noticeInterval) {

    private static final Pattern PRICE = Pattern.compile("^([a-z][a-z0-9_]{0,39}):([A-Za-z0-9_]{1,255})$");

    BillingProperties {
        Objects.requireNonNull(appUrl, "appUrl must not be null");
        Objects.requireNonNull(stripeApiUrl, "stripeApiUrl must not be null");
        // An unset environment variable gives an empty entry.
        prices = Objects.requireNonNull(prices, "prices must not be null").stream().map(String::strip)
                .filter(price -> !price.isEmpty()).toList();
        Objects.requireNonNull(timeout, "timeout must not be null");
        Objects.requireNonNull(signatureTolerance, "signatureTolerance must not be null");
        Objects.requireNonNull(eventRetention, "eventRetention must not be null");
        Objects.requireNonNull(cleanupInterval, "cleanupInterval must not be null");
        Objects.requireNonNull(noticeInterval, "noticeInterval must not be null");
        final String scheme = appUrl.getScheme() == null ? "" : appUrl.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https") || appUrl.getHost() == null) {
            throw new IllegalArgumentException("openmetrics.billing.app-url must be an absolute HTTP or HTTPS address");
        }
        for (final String price : prices) {
            if (!PRICE.matcher(price).matches()) {
                throw new IllegalArgumentException(
                        "openmetrics.billing.prices must be a list of plan_id:stripe_price_id, not " + price);
            }
        }
        if (trialDays < 0 || trialDays > 730) {
            throw new IllegalArgumentException("openmetrics.billing.trial-days must be from 0 to 730");
        }
        stripeSecretKey = blankToNull(stripeSecretKey);
        stripeWebhookSecret = blankToNull(stripeWebhookSecret);
        earlyAccessCoupon = blankToNull(earlyAccessCoupon);
    }

    private static @Nullable String blankToNull(final @Nullable String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    /** Whether the server bills through Stripe. */
    boolean enabled() {
        return stripeSecretKey != null && stripeWebhookSecret != null && !prices.isEmpty();
    }

    /** The Stripe price of each plan checkout offers, by plan id, in the configured order. */
    Map<String, String> pricesByPlan() {
        final Map<String, String> result = new LinkedHashMap<>();
        for (final String price : prices) {
            final String[] parts = price.split(":", 2);
            result.putIfAbsent(parts[0], parts[1]);
        }
        return result;
    }

    /** The plan a Stripe price is for. */
    Optional<String> planOfPrice(final @Nullable String priceId) {
        return pricesByPlan().entrySet().stream().filter(entry -> entry.getValue().equals(priceId))
                .map(Map.Entry::getKey).findFirst();
    }

    /** The web app's address for a path, such as {@code /billing}. */
    String link(final String path) {
        final String base = appUrl.toString();
        return (base.endsWith("/") ? base.substring(0, base.length() - 1) : base) + path;
    }
}
