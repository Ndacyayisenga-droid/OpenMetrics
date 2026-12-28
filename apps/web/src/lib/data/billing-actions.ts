"use server";

import { ApiError } from "@openmetrics/api-client";
import { unstable_rethrow } from "next/navigation";
import { keepsIdempotencyKey } from "@/lib/data/idempotency";
import { getDataSource } from "@/lib/data/source";
import type { MessageKey } from "@/lib/messages";

// Server actions for Billing & Usage. They return Stripe's address; the browser goes there. Payment details are
// entered at Stripe only.

export type BillingRedirectResult = { ok: true; url: string } | { ok: false; error: MessageKey; keepKey: boolean };

/** Starts a Stripe Checkout session for a plan. */
export async function startCheckout(organizationId: string, planId: string, idempotencyKey: string): Promise<BillingRedirectResult> {
  return redirect(() => getDataSource().then((source) => source.createCheckoutSession(organizationId, planId, idempotencyKey)));
}

/** Opens Stripe's customer portal: plan changes, payment method, invoices, cancellation. */
export async function openBillingPortal(organizationId: string, idempotencyKey: string): Promise<BillingRedirectResult> {
  return redirect(() => getDataSource().then((source) => source.createPortalSession(organizationId, idempotencyKey)));
}

async function redirect(call: () => Promise<{ url: string }>): Promise<BillingRedirectResult> {
  try {
    const { url } = await call();
    // Only Stripe's own pages: anything else would be a backend fault, not a place to send the browser.
    if (!/^https:\/\/([a-z0-9-]+\.)*stripe\.com\//.test(url)) return { ok: false, error: "billingPage.failed", keepKey: false };
    return { ok: true, url };
  } catch (error) {
    unstable_rethrow(error);
    return { ok: false, error: failure(error), keepKey: keepsIdempotencyKey(error) };
  }
}

function failure(error: unknown): MessageKey {
  if (!(error instanceof ApiError)) return "billingPage.failed";
  switch (error.code) {
    case "conflict":
      return "billingPage.conflict";
    case "forbidden":
      return "billingPage.forbidden";
    default:
      return "billingPage.failed";
  }
}
