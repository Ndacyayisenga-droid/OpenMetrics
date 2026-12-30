"use client";

import { useState } from "react";
import Link from "next/link";
import { Target } from "lucide-react";
import type { Schemas } from "@openmetrics/api-client";
import { DonutChart } from "@/components/common/DonutChart";
import { ExportMenu } from "@/components/common/ExportMenu";
import { EmptyState } from "@/components/common/EmptyState";
import { ChangeBadge } from "@/components/common/MetricCard";
import { MetricInfo } from "@/components/common/MetricInfo";
import { Panel, ViewAllLink } from "@/components/common/Panel";
import { StatCard } from "@/components/dashboard/StatCard";
import { TrafficOverviewCard } from "@/components/dashboard/TrafficOverviewCard";
import { goalTarget, RateCell, RevenueCell, revenueCurrency } from "@/components/goals/GoalsView";
import { AcquisitionTab } from "@/components/reports/AcquisitionTab";
import { channelSlices } from "@/components/reports/channels";
import { CustomReports } from "@/components/reports/CustomReports";
import { EmailReports } from "@/components/reports/EmailReports";
import { EngagementTab } from "@/components/reports/EngagementTab";
import { reportExport } from "@/components/reports/exports";
import { LocationsTab } from "@/components/reports/LocationsTab";
import { RevenuePanel } from "@/components/reports/RevenuePanel";
import { REPORTS_TABS } from "@/components/reports/tabs";
import { buttonVariants } from "@/components/ui/button";
import { Tabs, TabsContent, TabsList, TabsTrigger } from "@/components/ui/tabs";
import type {
  AcquisitionData,
  ChartAnnotation,
  EngagementData,
  GoalsData,
  LocationData,
  OverviewData,
  RevenueData,
} from "@/lib/data/types";
import { formatNumber, t } from "@/lib/messages";
import { cn } from "@/lib/utils";

/** Reports → Conversions: each goal's conversions and conversion rate in the range, with the filters. */
function ConversionsTab({ data }: { data: GoalsData }) {
  const revenueIn = revenueCurrency(data.goals, data.currency);
  return (
    <Panel
      title={t("goalsPage.yourGoals")}
      info={
        <MetricInfo
          ids={revenueIn ? ["conversions", "conversion-rate", "revenue"] : ["conversions", "conversion-rate"]}
          label={t("reportsPage.tabConversions")}
        />
      }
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
                  {goal.change !== null && (
                    <span className="ml-2 text-xs">
                      <ChangeBadge value={goal.change} title={data.comparedWith ?? undefined} />
                    </span>
                  )}
                  {revenueIn && goal.revenue !== null && (
                    <span className="block text-muted-foreground">
                      {t("goals.col.revenue")}{" "}
                      <span className="text-foreground">
                        <RevenueCell goal={goal} currency={revenueIn} comparedWith={data.comparedWith} />
                      </span>
                    </span>
                  )}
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
 * The Reports tabs, all with the site's data for the range and filters: Overview, Acquisition, Engagement, Locations
 * and Conversions; Custom, the site's saved custom reports and the builder; and, for owners and admins, Email reports.
 */
export function ReportsView({
  siteId,
  overview,
  annotations,
  acquisition,
  engagement,
  locations,
  conversions,
  revenue,
  reports = [],
  tab = "overview",
  reportId,
  schedules,
}: {
  /** The site, to show and change annotations on the Overview's traffic chart; none without a site. */
  siteId?: string;
  overview: OverviewData;
  annotations: readonly ChartAnnotation[];
  acquisition: AcquisitionData;
  engagement: EngagementData;
  locations: LocationData;
  conversions: GoalsData;
  revenue: RevenueData;
  /** The site's custom reports, sorted by name. */
  reports?: readonly Schemas["Report"][];
  /** The tab shown first (`reportsTab` in ./tabs.ts). */
  tab?: string;
  /** The custom report opened first, as the links in report emails give it. */
  reportId?: string;
  /**
   * The site's email report schedules for owners and admins (`null` when they could not be loaded); without them,
   * for other members, there is no Email reports tab.
   */
  schedules?: readonly Schemas["ReportSchedule"][] | null;
}) {
  const emails = siteId !== undefined && schedules !== undefined;
  const [selected, setSelected] = useState(tab);
  // A link to another tab (?tab=) opens it, as it did when the tab was only the initial one.
  const [linked, setLinked] = useState(tab);
  if (tab !== linked) {
    setLinked(tab);
    setSelected(tab);
  }
  const exported = reportExport(selected, { overview, acquisition, engagement, locations, conversions });
  return (
    <Tabs value={selected} onValueChange={(value: string) => setSelected(value)} className="gap-6">
      <div className="flex items-center gap-4 border-b border-border">
        <TabsList variant="line" className="h-10 min-w-0 flex-1 justify-start gap-8 overflow-x-auto px-0">
          {REPORTS_TABS
            .filter((entry) => entry.value !== "email" || emails)
            .map((entry) => (
              <TabsTrigger key={entry.value} value={entry.value} className={tabClass}>
                {t(entry.labelKey)}
              </TabsTrigger>
            ))}
        </TabsList>
        {/* The open tab's rows; Custom and Email reports have none. */}
        {exported && exported.rows.length > 0 && <ExportMenu rows={exported.rows} filename={exported.filename} />}
      </div>

      <TabsContent value="overview" className="flex flex-col gap-5">
        {overview.stats.length > 0 && (
          <section className="grid gap-5 sm:grid-cols-2 xl:grid-cols-4">
            {overview.stats.map((metric) => (
              <StatCard key={metric.id} metric={metric} />
            ))}
          </section>
        )}
        <section className="grid gap-5 xl:grid-cols-[1.6fr_1fr]">
          <TrafficOverviewCard data={overview.traffic} siteId={siteId} annotations={annotations} />
          <Panel
            title={t("reportsPage.sources")}
            info={<MetricInfo ids={["channel"]} label={t("reportsPage.sources")} />}
            contentClassName="flex flex-1 items-center"
          >
            <DonutChart slices={channelSlices(acquisition.breakdowns.channel)} />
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
        <RevenuePanel data={revenue} annotations={annotations} />
      </TabsContent>

      <TabsContent value="custom">
        <CustomReports siteId={siteId} reports={reports} initialReportId={reportId} />
      </TabsContent>

      {emails && (
        <TabsContent value="email">
          <EmailReports siteId={siteId} schedules={schedules} reports={reports} />
        </TabsContent>
      )}
    </Tabs>
  );
}
