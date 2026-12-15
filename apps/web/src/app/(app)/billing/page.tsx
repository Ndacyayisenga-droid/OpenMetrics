import type { Metadata } from "next";
import Link from "next/link";
import { connection } from "next/server";
import { ArrowRight, Check, CircleCheck, Crown, Plus } from "lucide-react";
import { Panel, ViewAllLink } from "@/components/common/Panel";
import { PageHeader, PageShell } from "@/components/common/PageHeader";
import { SampleDataBadge } from "@/components/common/SampleData";
import { UsageHistoryChart } from "@/components/billing/UsageHistoryChart";
import { UsageRing } from "@/components/billing/UsageRing";
import { Button } from "@/components/ui/button";
import { billingPlan } from "@/lib/data/mock-only";
import { getSites } from "@/lib/data/sites";
import { getUsageSummary } from "@/lib/data/usage";
import { formatCompact, formatCurrency, formatLongDate, t } from "@/lib/messages";

export const metadata: Metadata = { title: t("billingPage.title") };

const primaryBtn = "h-9 bg-violet-600 px-3 font-normal text-white hover:bg-violet-700";

function UsageStat({ label, used, total }: { label: string; used: string; total: string }) {
  return (
    <div>
      <p className="text-[13px] text-muted-foreground">{label}</p>
      <p className="mt-0.5 text-lg font-normal tabular-nums">{t("billingPage.ofQuota", { used, total })}</p>
    </div>
  );
}

export default async function BillingPage() {
  // Usage depends on today's date, so this page renders per request.
  await connection();
  const [usage, sites] = await Promise.all([getUsageSummary(new Date()), getSites()]);
  const billing = billingPlan;
  const eventsPct = usage.eventsUsed / billing.eventLimit;

  return (
    <PageShell>
      <PageHeader
        title={t("billingPage.title")}
        subtitle={t("billingPage.subtitle")}
        actions={
          <Button className={primaryBtn}>
            <Plus className="size-4" aria-hidden />
            {t("billingPage.upgrade")}
          </Button>
        }
      />

      <section className="grid gap-5 lg:grid-cols-2 xl:grid-cols-[1fr_1.15fr_1.15fr]">
        <Panel
          title={t("billingPage.currentPlan")}
          action={<SampleDataBadge />}
          contentClassName="flex flex-1 flex-col"
        >
          <div className="flex items-center gap-2.5">
            <span className="grid size-7 place-items-center rounded-full bg-violet-100 text-violet-600">
              <Crown className="size-3.5" strokeWidth={2} aria-hidden />
            </span>
            <p className="text-[15px] font-medium">{billing.plan}</p>
          </div>
          <p className="mt-4">
            <span className="text-2xl font-normal tabular-nums">{formatCurrency(billing.price)}</span>{" "}
            <span className="text-sm text-muted-foreground">{t("billingPage.perMonth")}</span>
          </p>
          <p className="mt-1 text-[13px] text-muted-foreground">
            {t("billingPage.renews", { date: formatLongDate(billing.renewsOn) })}
          </p>
          <Button className={`${primaryBtn} mt-5 w-fit px-4`}>{t("billingPage.manage")}</Button>
          <ul className="mt-6 flex flex-col gap-2.5 border-t border-border pt-5">
            {billing.features.map((f) => (
              <li key={f} className="flex items-center gap-2.5 text-sm text-foreground/85">
                <span className="grid size-4.5 place-items-center rounded-full bg-emerald-100 text-emerald-600">
                  <Check className="size-3" strokeWidth={2.5} aria-hidden />
                </span>
                {f}
              </li>
            ))}
          </ul>
        </Panel>

        <Panel title={t("billingPage.usage")} contentClassName="flex flex-1 flex-col gap-6">
          <div className="flex items-center gap-8">
            <UsageRing value={eventsPct} label={`${Math.round(eventsPct * 100)}% ${t("billingPage.events")}`} />
            <div className="flex flex-col gap-5">
              <UsageStat
                label={t("billingPage.events")}
                used={formatCompact(usage.eventsUsed)}
                total={formatCompact(billing.eventLimit)}
              />
              <UsageStat
                label={t("billingPage.websites")}
                used={String(sites.length)}
                total={String(billing.websites.limit)}
              />
            </div>
          </div>
          <div className="mt-auto flex gap-3 rounded-lg bg-emerald-50 px-4 py-3 ring-1 ring-emerald-100">
            <CircleCheck className="mt-0.5 size-4 shrink-0 text-emerald-600" aria-hidden />
            <div>
              <p className="text-sm text-emerald-900">{t("billingPage.onTrack")}</p>
              <p className="text-[13px] text-emerald-800/80">{t("billingPage.onTrackText")}</p>
            </div>
          </div>
        </Panel>

        <Panel
          title={t("billingPage.history")}
          action={<ViewAllLink href="/reports" />}
          className="lg:col-span-2 xl:col-span-1"
          contentClassName="flex flex-1 flex-col gap-5"
        >
          <UsageHistoryChart history={usage.history} limit={billing.eventLimit} />
          <div className="mt-auto rounded-lg bg-muted/50 px-4 py-3">
            <p className="text-sm">{t("billingPage.needMore")}</p>
            <p className="mt-0.5 text-[13px] text-muted-foreground">{t("billingPage.needMoreText")}</p>
            <Link href="/billing" className="mt-2 inline-flex items-center gap-1 text-[13px] text-link hover:underline">
              {t("billingPage.viewPlans")}
              <ArrowRight className="size-3.5" aria-hidden />
            </Link>
          </div>
        </Panel>
      </section>
    </PageShell>
  );
}
