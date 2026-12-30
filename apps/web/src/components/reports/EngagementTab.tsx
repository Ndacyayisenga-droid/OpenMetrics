"use client";

import { ArrowDownRight, FileText, Timer, Waypoints } from "lucide-react";
import { EmptyState } from "@/components/common/EmptyState";
import { ChangeBadge, MetricCard } from "@/components/common/MetricCard";
import { MetricInfo } from "@/components/common/MetricInfo";
import { Panel } from "@/components/common/Panel";
import { FilterButton } from "@/components/filters/FilterButton";
import { Tabs, TabsContent, TabsList, TabsTrigger } from "@/components/ui/tabs";
import type { GlossaryId } from "@/lib/glossary";
import type { EngagementData, PageSort, PageStats, PeriodValue } from "@/lib/data/types";
import { formatDuration, formatNumber, formatPercent, t, type MessageKey } from "@/lib/messages";

const dash = "–";

/** Each order of the pages, with the columns shown after the page. */
const pageTabs: { sort: PageSort; labelKey: MessageKey; columns: { labelKey: MessageKey; cell: (page: PageStats) => string }[] }[] = [
  {
    sort: "entries",
    labelKey: "engagement.entryPages",
    columns: [
      { labelKey: "engagement.entries", cell: (page) => formatNumber(page.entries) },
      { labelKey: "engagement.bounceRate", cell: (page) => (page.bounceRate === null ? dash : formatPercent(page.bounceRate)) },
    ],
  },
  {
    sort: "exits",
    labelKey: "engagement.exitPages",
    columns: [{ labelKey: "engagement.exits", cell: (page) => formatNumber(page.exits) }],
  },
  {
    sort: "pageviews",
    labelKey: "engagement.timeOnPage",
    columns: [
      { labelKey: "stats.pageviews", cell: (page) => formatNumber(page.pageviews) },
      { labelKey: "engagement.timeOnPage", cell: (page) => (page.timeOnPage === null ? dash : formatDuration(page.timeOnPage)) },
      { labelKey: "engagement.scrollDepth", cell: (page) => (page.scrollDepth === null ? dash : formatPercent(page.scrollDepth)) },
    ],
  },
];

function PageTable({ pages, tab }: { pages: readonly PageStats[]; tab: (typeof pageTabs)[number] }) {
  if (pages.length === 0) {
    return <EmptyState icon={Waypoints} title={t("empty.noData.title")} description={t("empty.noData.text")} />;
  }
  return (
    <table className="w-full text-sm">
      <thead>
        <tr className="text-left text-xs text-muted-foreground">
          <th scope="col" className="pb-2 font-normal">{t("engagement.page")}</th>
          {tab.columns.map((column) => (
            <th key={column.labelKey} scope="col" className="pb-2 pl-4 text-right font-normal">
              {t(column.labelKey)}
            </th>
          ))}
        </tr>
      </thead>
      <tbody>
        {pages.map((page) => (
          <tr key={page.page} className="border-t border-border">
            <th scope="row" className="max-w-0 truncate py-2 text-left font-normal">
              <FilterButton dimension="page" value={page.page} label={page.page} />
            </th>
            {tab.columns.map((column) => (
              <td key={column.labelKey} className="py-2 pl-4 text-right whitespace-nowrap text-foreground/80 tabular-nums">
                {column.cell(page)}
              </td>
            ))}
          </tr>
        ))}
      </tbody>
    </table>
  );
}

function Stat({ icon, tone, labelKey, glossary, period, format, lowerIsBetter }: {
  icon: typeof Timer; tone: string; labelKey: MessageKey; glossary: GlossaryId; period: PeriodValue; format: (value: number) => string; lowerIsBetter?: boolean;
}) {
  return (
    <MetricCard
      icon={icon}
      iconClassName={tone}
      label={t(labelKey)}
      info={<MetricInfo ids={[glossary]} label={t(labelKey)} />}
      value={period.value === null ? dash : format(period.value)}
      footer={period.change !== null && <ChangeBadge value={period.change} unit={period.changeUnit} lowerIsBetter={lowerIsBetter} />}
    />
  );
}

const tabClass = "flex-none px-0 font-normal data-active:text-violet-600 after:bg-violet-600!";

/** Reports → Engagement: how long visits last and how many bounce, and the pages visits start and end on. */
export function EngagementTab({ data }: { data: EngagementData }) {
  return (
    <>
      <section className="grid gap-5 md:grid-cols-3">
        <Stat icon={Timer} tone="bg-fuchsia-100 text-fuchsia-600" labelKey="reportsPage.avgDuration" glossary="visit-duration" period={data.visitDuration} format={formatDuration} />
        <Stat icon={ArrowDownRight} tone="bg-orange-100 text-orange-500" labelKey="reportsPage.bounceRate" glossary="bounce-rate" period={data.bounceRate} format={formatPercent} lowerIsBetter />
        <Stat icon={FileText} tone="bg-blue-100 text-blue-600" labelKey="reportsPage.pagesPerVisit" glossary="views-per-visit" period={data.viewsPerVisit} format={(value) => value.toFixed(2)} />
      </section>
      <Panel title={t("engagement.pages")} info={<MetricInfo ids={["entry-pages", "exit-pages", "time-on-page", "scroll-depth"]} label={t("engagement.pages")} />}>
        <Tabs defaultValue="entries" className="gap-4">
          <TabsList variant="line" className="h-8 w-full justify-start gap-4 overflow-x-auto border-b border-border px-0">
            {pageTabs.map((tab) => (
              <TabsTrigger key={tab.sort} value={tab.sort} className={tabClass}>
                {t(tab.labelKey)}
              </TabsTrigger>
            ))}
          </TabsList>
          {pageTabs.map((tab) => (
            <TabsContent key={tab.sort} value={tab.sort}>
              <PageTable pages={data.pages[tab.sort]} tab={tab} />
            </TabsContent>
          ))}
        </Tabs>
      </Panel>
    </>
  );
}
