"use client";

import Link from "next/link";
import { Eye, LayoutTemplate, Target, Timer, Users, type LucideIcon } from "lucide-react";
import { DonutChart } from "@/components/common/DonutChart";
import { EmptyState } from "@/components/common/EmptyState";
import { MetricCard } from "@/components/common/MetricCard";
import { MetricInfo } from "@/components/common/MetricInfo";
import { Panel, ViewAllLink } from "@/components/common/Panel";
import { SampleDataNotice } from "@/components/common/SampleData";
import { goalTarget, RateCell } from "@/components/goals/GoalsView";
import { AcquisitionTab } from "@/components/reports/AcquisitionTab";
import { EngagementTab } from "@/components/reports/EngagementTab";
import { LocationsTab } from "@/components/reports/LocationsTab";
import { RevenuePanel } from "@/components/reports/RevenuePanel";
import { TrendChart, TrendLegend, type TrendSeries } from "@/components/common/TrendChart";
import { buttonVariants } from "@/components/ui/button";
import { Card } from "@/components/ui/card";
import { Tabs, TabsContent, TabsList, TabsTrigger } from "@/components/ui/tabs";
// TODO(P2-19 #104): Reports tabs from the stats API (Phase 2).
import { reportStats, trafficSources } from "@/lib/app-data";
import type { AcquisitionData, EngagementData, GoalsData, LocationData, RevenueData } from "@/lib/data/types";
import { traffic } from "@/lib/dashboard-data";
import { formatCompact, formatDuration, formatNumber, t, type MessageKey } from "@/lib/messages";
import { cn } from "@/lib/utils";

const tabs: { value: string; labelKey: MessageKey }[] = [
  { value: "overview", labelKey: "reportsPage.tabOverview" },
  { value: "acquisition", labelKey: "reportsPage.tabAcquisition" },
  { value: "engagement", labelKey: "reportsPage.tabEngagement" },
  { value: "locations", labelKey: "reportsPage.tabLocations" },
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

/** Reports → Conversions: each goal's conversions and conversion rate in the range, with the filters. */
function ConversionsTab({ data }: { data: GoalsData }) {
  return (
    <Panel
      title={t("goalsPage.yourGoals")}
      info={<MetricInfo ids={["conversions", "conversion-rate"]} label={t("reportsPage.tabConversions")} />}
      action={data.goals.length > 0 && <ViewAllLink href="/goals" />}
    >
      {data.goals.length === 0 ? (
        <EmptyState
          icon={Target}
          title={t("empty.noGoals.title")}
          description={t("empty.noGoals.text")}
          action={
            <Link href="/goals" className={cn(buttonVariants({ variant: "outline" }), "h-8 px-3 font-normal")}>
              {t("nav.goals")}
            </Link>
          }
        />
      ) : (
        <>
          <p className="mb-4 text-[13px] text-muted-foreground">{t("goals.reportText")}</p>
          <ul className="flex flex-col divide-y divide-border">
            {data.goals.map((goal) => (
              <li key={goal.id} className="grid items-center gap-x-6 gap-y-2 py-3 sm:grid-cols-[1fr_auto_minmax(12rem,1fr)]">
                <div className="min-w-0">
                  <p className="truncate text-sm">{goal.name}</p>
                  <p className="truncate font-mono text-[12px] text-muted-foreground">{goalTarget(goal)}</p>
                </div>
                <p className="text-sm tabular-nums sm:text-right">
                  {formatNumber(goal.conversions)}{" "}
                  <span className="text-muted-foreground">{t("stats.conversions").toLowerCase()}</span>
                </p>
                <RateCell goal={goal} />
              </li>
            ))}
          </ul>
        </>
      )}
    </Panel>
  );
}

const tabClass = "flex-none px-0 text-sm font-normal data-active:text-violet-600 after:bg-violet-600!";

/**
 * The Reports tabs. Acquisition, Engagement, Locations and Conversions show the site's data; the Overview tab still
 * shows sample data and says so.
 */
export function ReportsView({
  acquisition,
  engagement,
  locations,
  conversions,
  revenue,
}: {
  acquisition: AcquisitionData;
  engagement: EngagementData;
  locations: LocationData;
  conversions: GoalsData;
  revenue: RevenueData;
}) {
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
        <section className="grid gap-5 sm:grid-cols-3">
          <Stat icon={Users} tone="bg-violet-100 text-violet-600" label={t("stats.visitors")} value={formatNumber(reportStats.visitors.value)} change={reportStats.visitors.change} />
          <Stat icon={Eye} tone="bg-blue-100 text-blue-600" label={t("stats.pageviews")} value={formatNumber(reportStats.pageviews.value)} change={reportStats.pageviews.change} />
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
        <EngagementTab data={engagement} />
      </TabsContent>

      <TabsContent value="locations" className="flex flex-col gap-5">
        <LocationsTab data={locations} />
      </TabsContent>

      <TabsContent value="conversions" className="flex flex-col gap-5">
        <ConversionsTab data={conversions} />
        <RevenuePanel data={revenue} />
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
