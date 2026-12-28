"use client";

import { useState, useTransition } from "react";
import { openBillingPortal, startCheckout } from "@/lib/data/billing-actions";
import type { MessageKey } from "@/lib/messages";
import { useIdempotencyKey } from "@/lib/use-idempotency-key";

/** Sends the browser to Stripe; replaced in tests. */
export const navigation = { assign: (url: string) => window.location.assign(url) };

export type BillingRedirect = { action: "checkout"; planId: string } | { action: "portal" };

/** Opens Stripe's checkout for a plan or its customer portal, with one Idempotency-Key per attempt. */
export function useBillingRedirect(organizationId: string): {
  go: (input: BillingRedirect) => void;
  pending: boolean;
  error: MessageKey | null;
} {
  const [error, setError] = useState<MessageKey | null>(null);
  const [pending, startTransition] = useTransition();
  const idempotency = useIdempotencyKey();

  function go(input: BillingRedirect) {
    if (pending) return;
    const key = idempotency.keyFor({ organizationId, input });
    setError(null);
    startTransition(async () => {
      const result =
        input.action === "checkout"
          ? await startCheckout(organizationId, input.planId, key)
          : await openBillingPortal(organizationId, key);
      if (result.ok) {
        idempotency.reset();
        navigation.assign(result.url);
        return;
      }
      if (!result.keepKey) idempotency.reset();
      setError(result.error);
    });
  }

  return { go, pending, error };
}
