"use client";

import Link from "next/link";
import { ArrowDownRight, ChartBar, Eye, FileText, LayoutTemplate, MousePointer2, Timer, Users, type LucideIcon } from "lucide-react";
import { DonutChart } from "@/components/common/DonutChart";
import { EmptyState } from "@/components/common/EmptyState";
import { MetricCard } from "@/components/common/MetricCard";
import { Panel, ViewAllLink } from "@/components/common/Panel";
import { SampleDataNotice } from "@/components/common/SampleData";
import { ShareBar } from "@/components/common/ShareBar";
import { AcquisitionTab } from "@/components/reports/AcquisitionTab";
import { TrendChart, TrendLegend, type TrendSeries } from "@/components/common/TrendChart";
import { buttonVariants } from "@/components/ui/button";
import { Card } from "@/components/ui/card";
import { Tabs, TabsContent, TabsList, TabsTrigger } from "@/components/ui/tabs";
// TODO(P2-07 #92, P2-19 #104): Reports tabs from the stats API (Phase 2).
import { engagementStats, initialGoals, reportStats, trafficSources } from "@/lib/app-data";
import type { AcquisitionData } from "@/lib/data/types";
import { topPages, traffic } from "@/lib/dashboard-data";
import { formatCompact, formatDuration, formatNumber, formatPercent, t, type MessageKey } from "@/lib/messages";
import { cn } from "@/lib/utils";

const tabs: { value: string; labelKey: MessageKey }[] = [
  { value: "overview", labelKey: "reportsPage.tabOverview" },
  { value: "acquisition", labelKey: "reportsPage.tabAcquisition" },
  { value: "engagement", labelKey: "reportsPage.tabEngagement" },
  { value: "conversions", labelKey: "reportsPage.tabConversions" },
  { value: "custom", labelKey: "reportsPage.tabCustom" },
];

const trendSeries: TrendSeries[] = [
  { key: "visitors", label: t("traffic.visitors"), color: "var(--chart-1)" },
  { key: "pageviews", label: t("traffic.pageviews"), color: "var(--chart-2)" },
];

function Change({ value, invert = false }: { value: number; invert?: boolean }) {
  const good = invert ? value < 0 : value > 0;
  return (
    <span className={cn("tabular-nums", good ? "text-success" : "text-destructive")}>
      {value > 0 ? "↑" : "↓"} {Math.abs(value).toFixed(1)}%
    </span>
  );
}

function Stat({ icon, tone, label, value, change, invert }: {
  icon: LucideIcon; tone: string; label: string; value: string; change: number; invert?: boolean;
}) {
  return <MetricCard icon={icon} iconClassName={tone} label={label} value={value} footer={<Change value={change} invert={invert} />} />;
}

function ShareList({ items, max }: { items: { label: string; share: number }[]; max: number }) {
  if (items.length === 0) {
    return <EmptyState icon={ChartBar} title={t("empty.noData.title")} description={t("empty.noData.text")} />;
  }
  return (
    <ul className="flex flex-col gap-5">
      {items.map((i) => (
        <li key={i.label} className="grid grid-cols-[1fr_auto] items-center gap-x-4 gap-y-2">
          <span className="truncate text-sm">{i.label}</span>
          <span className="row-span-2 text-sm text-foreground/80 tabular-nums">{formatPercent(i.share)}</span>
          <ShareBar value={i.share} max={max} label={i.label} />
        </li>
      ))}
    </ul>
  );
}

const tabClass = "flex-none px-0 text-sm font-normal data-active:text-violet-600 after:bg-violet-600!";

/** The Reports tabs. Acquisition shows the site's data; the other tabs still show sample data and say so. */
export function ReportsView({ acquisition }: { acquisition: AcquisitionData }) {
  const goalTotal = initialGoals.reduce((sum, g) => sum + g.conversions, 0);

  return (
    <Tabs defaultValue="overview" className="gap-6">
      <TabsList variant="line" className="h-10 w-full justify-start gap-8 overflow-x-auto border-b border-border px-0">
        {tabs.map((tab) => (
          <TabsTrigger key={tab.value} value={tab.value} className={tabClass}>
            {t(tab.labelKey)}
          </TabsTrigger>
        ))}
      </TabsList>

      <TabsContent value="overview" className="flex flex-col gap-5">
        <SampleDataNotice />
        <section className="grid gap-5 sm:grid-cols-2 xl:grid-cols-4">
          <Stat icon={Users} tone="bg-violet-100 text-violet-600" label={t("stats.visitors")} value={formatNumber(reportStats.visitors.value)} change={reportStats.visitors.change} />
          <Stat icon={Eye} tone="bg-blue-100 text-blue-600" label={t("stats.pageviews")} value={formatNumber(reportStats.pageviews.value)} change={reportStats.pageviews.change} />
          <Stat icon={MousePointer2} tone="bg-emerald-100 text-emerald-600" label={t("stats.conversions")} value={formatNumber(reportStats.conversions.value)} change={reportStats.conversions.change} />
          <Stat icon={Timer} tone="bg-fuchsia-100 text-fuchsia-600" label={t("reportsPage.avgDuration")} value={formatDuration(reportStats.avgDurationSeconds.value)} change={reportStats.avgDurationSeconds.change} />
        </section>
        <section className="grid gap-5 xl:grid-cols-[1.6fr_1fr]">
          <Panel title={t("reportsPage.trend")} action={<TrendLegend series={trendSeries} />} contentClassName="px-3">
            <TrendChart
              label={t("reportsPage.trend")}
              data={traffic}
              series={trendSeries}
              yTicks={[0, 10000, 20000, 30000, 40000]}
              yFormat={(v) => (v === 0 ? "0" : formatCompact(v).toLowerCase())}
              defaultIndex={22}
            />
          </Panel>
          <Panel title={t("reportsPage.sources")} contentClassName="flex flex-1 items-center">
            <DonutChart slices={trafficSources} />
          </Panel>
        </section>
      </TabsContent>

      <TabsContent value="acquisition" className="grid gap-5 xl:grid-cols-[1fr_1.4fr]">
        <AcquisitionTab data={acquisition} />
      </TabsContent>

      <TabsContent value="engagement" className="flex flex-col gap-5">
        <SampleDataNotice />
        <section className="grid gap-5 md:grid-cols-3">
          <Stat icon={Timer} tone="bg-fuchsia-100 text-fuchsia-600" label={t("reportsPage.avgDuration")} value={formatDuration(engagementStats.avgDurationSeconds.value)} change={engagementStats.avgDurationSeconds.change} />
          <Stat icon={ArrowDownRight} tone="bg-orange-100 text-orange-500" label={t("reportsPage.bounceRate")} value={formatPercent(engagementStats.bounceRate.value)} change={engagementStats.bounceRate.change} invert />
          <Stat icon={FileText} tone="bg-blue-100 text-blue-600" label={t("reportsPage.pagesPerVisit")} value={engagementStats.pagesPerVisit.value.toFixed(1)} change={engagementStats.pagesPerVisit.change} />
        </section>
        <Panel title={t("topPages.title")}>
          <ShareList items={topPages.map((p) => ({ label: p.path, share: p.share }))} max={40} />
        </Panel>
      </TabsContent>

      <TabsContent value="conversions" className="flex flex-col gap-5">
        <SampleDataNotice />
        <Panel title={t("goalsPage.yourGoals")} action={<ViewAllLink href="/goals" />}>
          <ShareList
            items={initialGoals.map((g) => ({ label: `${g.name} · ${formatNumber(g.conversions)}`, share: goalTotal > 0 ? (g.conversions / goalTotal) * 100 : 0 }))}
            max={70}
          />
        </Panel>
      </TabsContent>

      <TabsContent value="custom">
        <Card className="items-center gap-3 px-6 py-16 text-center">
          <span className="grid size-11 place-items-center rounded-full bg-violet-50 text-violet-500">
            <LayoutTemplate className="size-5" strokeWidth={1.5} aria-hidden />
          </span>
          <h2 className="text-base font-medium">{t("reportsPage.customTitle")}</h2>
          <p className="max-w-sm text-sm text-muted-foreground">{t("reportsPage.customText")}</p>
          <Link href="/goals" className={cn(buttonVariants({ variant: "outline" }), "mt-2 h-9 px-3 font-normal")}>
            {t("nav.goals")}
          </Link>
        </Card>
      </TabsContent>
    </Tabs>
  );
}
