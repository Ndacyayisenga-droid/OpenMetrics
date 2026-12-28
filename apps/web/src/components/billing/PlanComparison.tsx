"use client";

import type { Schemas } from "@openmetrics/api-client";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { LIVE } from "@/components/billing/PlanPanel";
import { useBillingRedirect } from "@/components/billing/use-billing-redirect";
import { formatNumber, t, type MessageKey } from "@/lib/messages";

type Feature = keyof Schemas["PlanEntitlements"];

/** The rows of the comparison, in order. */
const FEATURES: ReadonlyArray<[Feature, MessageKey]> = [
  ["events", "billingPage.feature.events"],
  ["non_production_events", "billingPage.feature.non_production_events"],
  ["team_members", "billingPage.feature.team_members"],
  ["api_keys", "billingPage.feature.api_keys"],
  ["shared_links", "billingPage.feature.shared_links"],
  ["require_mfa", "billingPage.feature.require_mfa"],
];

/** What a plan includes of a feature, as the table shows it. */
export function entitlementText(entitlement: Schemas["Entitlement"]): string {
  if (!entitlement.included) return t("billingPage.notIncluded");
  return entitlement.limit === null ? t("billingPage.unlimited") : formatNumber(entitlement.limit);
}

/**
 * Compares the current plan with the plans checkout offers, feature by feature (contracts/openapi.yaml,
 * `PlanEntitlements`). Owners without a subscription choose a plan here and go to Stripe's checkout; during one, plans
 * are changed in Stripe's customer portal.
 */
export function PlanComparison({ organizationId, billing }: { organizationId: string; billing: Schemas["Billing"] }) {
  const { go, pending, error } = useBillingRedirect(organizationId);
  const live = LIVE.includes(billing.status);
  const plans = billing.plans.some((plan) => plan.id === billing.plan.id) ? billing.plans : [billing.plan, ...billing.plans];
  const canChoose = billing.can_manage && !live;

  return (
    <div className="flex flex-col gap-3">
      <Table aria-label={t("billingPage.compare")}>
        <TableHeader>
          <TableRow>
            <TableHead scope="col">{t("billingPage.feature")}</TableHead>
            {plans.map((plan) => (
              <TableHead key={plan.id} scope="col">
                <span className="flex items-center gap-2">
                  {plan.name}
                  {plan.id === billing.plan.id && <Badge variant="secondary">{t("billingPage.yourPlan")}</Badge>}
                </span>
              </TableHead>
            ))}
          </TableRow>
        </TableHeader>
        <TableBody>
          {FEATURES.map(([feature, label]) => (
            <TableRow key={feature}>
              <TableHead scope="row" className="font-normal">
                {t(label)}
              </TableHead>
              {plans.map((plan) => (
                <TableCell key={plan.id} className="tabular-nums">
                  {feature === "require_mfa"
                    ? plan.entitlements.require_mfa.included
                      ? t("billingPage.included")
                      : t("billingPage.notIncluded")
                    : entitlementText(plan.entitlements[feature])}
                </TableCell>
              ))}
            </TableRow>
          ))}
          {canChoose && (
            <TableRow>
              <TableCell />
              {plans.map((plan) => (
                <TableCell key={plan.id}>
                  {plan.id !== billing.plan.id && billing.plans.some((offered) => offered.id === plan.id) && (
                    <Button variant="outline" disabled={pending} onClick={() => go({ action: "checkout", planId: plan.id })}>
                      {t("billingPage.subscribe", { plan: plan.name })}
                    </Button>
                  )}
                </TableCell>
              ))}
            </TableRow>
          )}
        </TableBody>
      </Table>
      <p className="text-[13px] text-muted-foreground">
        {canChoose
          ? `${billing.trial_available ? t("billingPage.trialNote") : ""}${t("billingPage.atStripe")}`
          : live && billing.can_manage
            ? t("billingPage.changeInPortal")
            : t("billingPage.ownersOnly")}
      </p>
      {error && (
        <p className="text-sm text-destructive" role="alert">
          {t(error)}
        </p>
      )}
    </div>
  );
}
