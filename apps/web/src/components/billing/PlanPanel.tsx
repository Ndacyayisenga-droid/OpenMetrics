"use client";

import type { Schemas } from "@openmetrics/api-client";
import { useBillingRedirect } from "@/components/billing/use-billing-redirect";
import { primaryButton } from "@/components/settings/data/shared";
import { Button } from "@/components/ui/button";
import { formatLongDate, t } from "@/lib/messages";

export { navigation } from "@/components/billing/use-billing-redirect";

/** The statuses in which the subscription's plan applies (the backend's StripeSubscription.LIVE). */
export const LIVE: ReadonlyArray<Schemas["Billing"]["status"]> = ["trialing", "active", "past_due"];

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
 * The Plan panel of Billing & Usage: the plan, where the subscription stands, and for owners during a subscription
 * Stripe's customer portal. Plans are chosen in the comparison below (PlanComparison).
 */
export function PlanPanel({ organizationId, billing }: { organizationId: string; billing: Schemas["Billing"] }) {
  const { go, pending, error } = useBillingRedirect(organizationId);
  const live = LIVE.includes(billing.status);
  const line = subscriptionLine(billing);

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
      {billing.enabled && billing.can_manage && !live && (
        <p className="text-[13px] text-muted-foreground">{t("billingPage.chooseBelow")}</p>
      )}
      {billing.enabled && billing.can_manage && live && (
        <div className="flex flex-col gap-2">
          <p className="text-[13px] text-muted-foreground">{t("billingPage.portalText")}</p>
          <Button className={`self-start ${primaryButton}`} disabled={pending} onClick={() => go({ action: "portal" })}>
            {t("billingPage.manage")}
          </Button>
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
