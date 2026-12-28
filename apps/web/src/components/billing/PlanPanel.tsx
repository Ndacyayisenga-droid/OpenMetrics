"use client";

import type { Schemas } from "@openmetrics/api-client";
import { useState, useTransition } from "react";
import { Button } from "@/components/ui/button";
import { openBillingPortal, startCheckout } from "@/lib/data/billing-actions";
import { formatLongDate, t, type MessageKey } from "@/lib/messages";
import { useIdempotencyKey } from "@/lib/use-idempotency-key";

/** The statuses in which the subscription's plan applies (the backend's StripeSubscription.LIVE). */
const LIVE: ReadonlyArray<Schemas["Billing"]["status"]> = ["trialing", "active", "past_due"];

/** Sends the browser to Stripe; replaced in tests. */
export const navigation = { assign: (url: string) => window.location.assign(url) };

/** The line that says where the subscription stands, or null without one. */
export function subscriptionLine(billing: Schemas["Billing"]): string | null {
  const periodEnd = billing.current_period_ends_at;
  switch (billing.status) {
    case "trialing":
      return billing.trial_ends_at ? t("billingPage.trialEnds", { date: formatLongDate(billing.trial_ends_at) }) : null;
    case "active":
      if (!periodEnd) return null;
      return billing.cancel_at_period_end
        ? t("billingPage.endsOn", { date: formatLongDate(periodEnd) })
        : t("billingPage.renewsOn", { date: formatLongDate(periodEnd) });
    case "past_due":
      return t("billingPage.pastDue");
    default:
      return null;
  }
}

/**
 * The Plan panel of Billing & Usage: the plan, where the subscription stands, and for owners on a server that bills
 * through Stripe, checkout for a plan or the customer portal. Payment details are entered at Stripe only.
 */
export function PlanPanel({ organizationId, billing }: { organizationId: string; billing: Schemas["Billing"] }) {
  const [error, setError] = useState<MessageKey | null>(null);
  const [pending, startTransition] = useTransition();
  const idempotency = useIdempotencyKey();
  const live = LIVE.includes(billing.status);
  const line = subscriptionLine(billing);

  function go(input: { action: "checkout"; planId: string } | { action: "portal" }) {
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

  return (
    <div className="flex flex-1 flex-col gap-3">
      <p className="text-sm font-medium">{t("billingPage.currentPlan", { plan: billing.plan.name })}</p>
      {line && <p className={billing.status === "past_due" ? "text-sm text-destructive" : "text-sm"}>{line}</p>}
      {!billing.enabled && (
        <>
          <p className="text-sm">{t("billingPage.earlyAccess")}</p>
          <p className="text-[13px] text-muted-foreground">{t("billingPage.planText")}</p>
        </>
      )}
      {billing.enabled && !billing.can_manage && (
        <p className="text-[13px] text-muted-foreground">{t("billingPage.ownersOnly")}</p>
      )}
      {billing.enabled && billing.can_manage && live && (
        <div className="flex flex-col gap-2">
          <p className="text-[13px] text-muted-foreground">{t("billingPage.portalText")}</p>
          <Button className="self-start" disabled={pending} onClick={() => go({ action: "portal" })}>
            {t("billingPage.manage")}
          </Button>
        </div>
      )}
      {billing.enabled && billing.can_manage && !live && billing.plans.length > 0 && (
        <div className="flex flex-col gap-2">
          <p className="text-[13px] text-muted-foreground">
            {billing.trial_available ? t("billingPage.chooseWithTrial") : t("billingPage.choose")}
          </p>
          <ul className="flex flex-wrap gap-2">
            {billing.plans.map((plan) => (
              <li key={plan.id}>
                <Button
                  variant="outline"
                  disabled={pending}
                  onClick={() => go({ action: "checkout", planId: plan.id })}
                >
                  {t("billingPage.subscribe", { plan: plan.name })}
                </Button>
              </li>
            ))}
          </ul>
          <p className="text-[13px] text-muted-foreground">{t("billingPage.atStripe")}</p>
        </div>
      )}
      {error && (
        <p className="text-sm text-destructive" role="alert">
          {t(error)}
        </p>
      )}
    </div>
  );
}
