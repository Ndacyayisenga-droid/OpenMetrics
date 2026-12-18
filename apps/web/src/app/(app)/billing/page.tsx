import type { Metadata } from "next";
import { connection } from "next/server";
import { Panel } from "@/components/common/Panel";
import { PageHeader, PageShell } from "@/components/common/PageHeader";
import { ComingSoonBadge } from "@/components/billing/ComingSoonBadge";
import { UsageHistoryChart } from "@/components/billing/UsageHistoryChart";
import { getSites } from "@/lib/data/sites";
import { getUsageSummary } from "@/lib/data/usage";
import { formatLongDate, formatNumber, t } from "@/lib/messages";

export const metadata: Metadata = { title: t("billingPage.title") };

/**
 * Billing & Usage (docs/ARCHITECTURE.md section 11.3): billable events from the usage ledger. Nobody is charged in
 * Phase 1, so plans and payment are marked as coming soon.
 */
export default async function BillingPage() {
  // Usage depends on today's date, so this page renders per request.
  await connection();
  const [usage, sites] = await Promise.all([getUsageSummary(new Date()), getSites()]);

  return (
    <PageShell>
      <PageHeader title={t("billingPage.title")} subtitle={t("billingPage.subtitle")} />

      <section className="grid gap-5 lg:grid-cols-2 xl:grid-cols-[1fr_1.4fr_1fr]">
        <Panel title={t("billingPage.usage")} contentClassName="flex flex-1 flex-col gap-5">
          <div>
            <p className="text-[32px] leading-tight font-normal tabular-nums">{formatNumber(usage.eventsUsed)}</p>
            <p className="text-sm text-muted-foreground">{t("billingPage.billableEvents")}</p>
          </div>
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
          action={<ComingSoonBadge />}
          className="lg:col-span-2 xl:col-span-1"
          contentClassName="flex flex-1 flex-col gap-3"
        >
          <p className="text-sm">{t("billingPage.earlyAccess")}</p>
          <p className="text-[13px] text-muted-foreground">{t("billingPage.planText")}</p>
        </Panel>
      </section>
    </PageShell>
  );
}
