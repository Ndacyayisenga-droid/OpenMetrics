import type { Metadata } from "next";
import { connection } from "next/server";
import { Panel } from "@/components/common/Panel";
import { PageHeader, PageShell } from "@/components/common/PageHeader";
import { Progress } from "@/components/ui/progress";
import { ComingSoonBadge } from "@/components/billing/ComingSoonBadge";
import { InvoiceList } from "@/components/billing/InvoiceList";
import { PlanComparison } from "@/components/billing/PlanComparison";
import { PlanPanel } from "@/components/billing/PlanPanel";
import { quotaMessage } from "@/components/layout/QuotaBanner";
import { UsageHistoryChart } from "@/components/billing/UsageHistoryChart";
import { getBillingState } from "@/lib/data/billing";
import { getQuotaNotice, type QuotaNotice } from "@/lib/data/quota";
import { getSites } from "@/lib/data/sites";
import type { UsagePeriodSummary } from "@/lib/data/types";
import { getUsageSummary } from "@/lib/data/usage";
import { initLocale } from "@/lib/i18n/request-locale";
import { formatLongDate, formatNumber, t } from "@/lib/messages";

export async function generateMetadata(): Promise<Metadata> {
  await initLocale();
  return { title: t("billingPage.title") };
}

/**
 * Billing & Usage (docs/ARCHITECTURE.md section 11.3): billable events from the usage ledger, this billing period's
 * production and other events against the plan's allowances, and a forecast; the plan, and for owners checkout and
 * Stripe's customer portal (#390). On a server that does not bill through Stripe, payment is marked as coming soon.
 */
export default async function BillingPage({ searchParams }: { searchParams: Promise<{ checkout?: string | string[] }> }) {
  await initLocale();
  // Usage depends on today's date, so this page renders per request.
  await connection();
  const [usage, sites, billing, quota, { checkout }] = await Promise.all([
    getUsageSummary(new Date()),
    getSites(),
    getBillingState(),
    getQuotaNotice(),
    searchParams,
  ]);
  const period = usage.period;
  const returned = checkout === "success" ? "billingPage.checkoutDone" : checkout === "cancelled" ? "billingPage.checkoutCancelled" : null;

  return (
    <PageShell>
      <PageHeader title={t("billingPage.title")} subtitle={t("billingPage.subtitle")} />
      {returned && (
        <p role="status" className="rounded-md border border-border bg-muted px-4 py-3 text-sm">
          {t(returned)}
        </p>
      )}

      <section className="grid gap-5 lg:grid-cols-2 xl:grid-cols-[1fr_1.4fr_1fr]">
        <Panel title={t("billingPage.usage")} contentClassName="flex flex-1 flex-col gap-5">
          {period ? (
            <PeriodUsage period={period} quota={quota} />
          ) : (
            <div>
              <p className="text-[32px] leading-tight font-normal tabular-nums">{formatNumber(usage.eventsUsed)}</p>
              <p className="text-sm text-muted-foreground">{t("billingPage.billableEvents")}</p>
            </div>
          )}
          <p className="text-[13px] text-muted-foreground">
            {usage.countedThrough
              ? t("billingPage.countedThrough", { date: formatLongDate(usage.countedThrough) })
              : t("billingPage.nothingCounted")}{" "}
            {t("billingPage.howCounted")}
          </p>
          <p className="mt-auto border-t border-border pt-4 text-sm">
            {t("billingPage.websitesCount", { count: formatNumber(sites.length) })}
          </p>
        </Panel>

        <Panel title={t("billingPage.history")} contentClassName="flex flex-1 flex-col gap-3">
          <UsageHistoryChart history={usage.history} />
          <p className="text-[13px] text-muted-foreground">{t("billingPage.historyText")}</p>
        </Panel>

        <Panel
          title={t("billingPage.plan")}
          action={billing?.billing.enabled ? undefined : <ComingSoonBadge />}
          className="lg:col-span-2 xl:col-span-1"
          contentClassName="flex flex-1 flex-col gap-3"
        >
          {billing ? (
            <PlanPanel organizationId={billing.organizationId} billing={billing.billing} />
          ) : (
            <>
              {period && <p className="text-sm font-medium">{t("billingPage.currentPlan", { plan: period.planName })}</p>}
              <p className="text-sm">{t("billingPage.earlyAccess")}</p>
              <p className="text-[13px] text-muted-foreground">{t("billingPage.planText")}</p>
            </>
          )}
        </Panel>
      </section>

      {billing?.billing.enabled && (
        <section className="grid gap-5">
          <Panel title={t("billingPage.compare")} contentClassName="flex flex-col gap-3">
            <PlanComparison organizationId={billing.organizationId} billing={billing.billing} />
          </Panel>
          {billing.billing.can_manage && (
            <Panel title={t("billingPage.invoices")} contentClassName="flex flex-col gap-3">
              <InvoiceList invoices={billing.invoices} />
            </Panel>
          )}
        </section>
      )}
    </PageShell>
  );
}

/** This period's production events against the allowance, the other environments, the forecast and the limit state. */
function PeriodUsage({ period, quota }: { period: UsagePeriodSummary; quota: QuotaNotice | null }) {
  const allowance = period.productionAllowance;
  const share = allowance ? Math.min(1, period.productionEvents / allowance) : null;
  return (
    <div className="flex flex-col gap-3">
      <div>
        <p className="text-[32px] leading-tight font-normal tabular-nums">{formatNumber(period.productionEvents)}</p>
        <p className="text-sm text-muted-foreground">{t("billingPage.productionEvents")}</p>
        <p className="text-sm">
          {allowance === null
            ? t("billingPage.noLimit")
            : t("billingPage.ofAllowance", { allowance: formatNumber(allowance) })}
        </p>
      </div>
      {share !== null && (
        <Progress value={Math.round(share * 100)} aria-label={t("billingPage.allowanceUsed")} />
      )}
      <p className="text-sm">
        {t("billingPage.otherEnvironments", { count: formatNumber(period.nonProductionEvents) })} (
        {period.nonProductionAllowance === null
          ? t("billingPage.otherNoLimit")
          : t("billingPage.otherAllowance", { allowance: formatNumber(period.nonProductionAllowance) })}
        )
      </p>
      {quota && (
        <p className={quota.state === "hard" ? "text-sm text-destructive" : "text-sm text-amber-800 dark:text-amber-300"}>
          {quotaMessage(quota)}
        </p>
      )}
      {period.productionForecast !== null && (
        <p className="text-sm">
          {t("billingPage.forecast", {
            count: formatNumber(period.productionForecast),
            date: formatLongDate(period.endsOn),
          })}
        </p>
      )}
    </div>
  );
}
