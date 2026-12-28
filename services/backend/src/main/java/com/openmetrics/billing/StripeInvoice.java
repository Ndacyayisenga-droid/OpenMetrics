package com.openmetrics.billing;

import java.time.Instant;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * The parts of a Stripe invoice the invoice list shows.
 *
 * @param id the invoice's id ({@code in_...})
 * @param number its number, or null while it is a draft
 * @param status Stripe's status: draft, open, paid, uncollectible or void
 * @param createdAt when it was created
 * @param total its total in the currency's smallest unit
 * @param currency the ISO 4217 code, lower case
 * @param hostedInvoiceUrl Stripe's page of the invoice, or null
 * @param pdfUrl the PDF, or null
 */
record StripeInvoice(String id, @Nullable String number, String status, Instant createdAt, long total, String currency,
        @Nullable String hostedInvoiceUrl, @Nullable String pdfUrl) {

    StripeInvoice {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(status, "status must not be null");
        Objects.requireNonNull(createdAt, "createdAt must not be null");
        Objects.requireNonNull(currency, "currency must not be null");
    }
}
