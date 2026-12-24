"use client";

import { Megaphone } from "lucide-react";
import { DonutChart, type DonutSlice } from "@/components/common/DonutChart";
import { EmptyState } from "@/components/common/EmptyState";
import { MetricInfo } from "@/components/common/MetricInfo";
import { Panel } from "@/components/common/Panel";
import { ShareBar } from "@/components/common/ShareBar";
import { Tabs, TabsContent, TabsList, TabsTrigger } from "@/components/ui/tabs";
import type { AcquisitionData, AcquisitionDimension, BreakdownShare } from "@/lib/data/types";
import { formatNumber, formatPercent, t, type MessageKey } from "@/lib/messages";

/** The channels of the glossary, each with its legend color. */
const channels: Record<string, { labelKey: MessageKey; color: string }> = {
  organic_search: { labelKey: "acquisition.channel.organic_search", color: "var(--chart-1)" },
  direct: { labelKey: "acquisition.channel.direct", color: "var(--chart-5)" },
  referral: { labelKey: "acquisition.channel.referral", color: "var(--chart-2)" },
  social: { labelKey: "acquisition.channel.social", color: "var(--chart-4)" },
  email: { labelKey: "acquisition.channel.email", color: "var(--chart-3)" },
  paid: { labelKey: "acquisition.channel.paid", color: "#06b6d4" },
};

function channelSlices(rows: readonly BreakdownShare[]): DonutSlice[] {
  return rows.map((row) => {
    const value = row.value ?? "unknown";
    const channel = channels[value];
    return { key: value, label: channel ? t(channel.labelKey) : value, share: row.share, color: channel?.color ?? "var(--muted-foreground)" };
  });
}

const breakdownTabs: { dimension: Exclude<AcquisitionDimension, "channel">; labelKey: MessageKey }[] = [
  { dimension: "source", labelKey: "acquisition.source" },
  { dimension: "medium", labelKey: "acquisition.medium" },
  { dimension: "campaign", labelKey: "acquisition.campaign" },
  { dimension: "term", labelKey: "acquisition.term" },
  { dimension: "content", labelKey: "acquisition.content" },
];

function BreakdownList({ rows, noneKey }: { rows: readonly BreakdownShare[]; noneKey: MessageKey }) {
  if (rows.length === 0) {
    return <EmptyState icon={Megaphone} title={t("empty.noData.title")} description={t("empty.noData.text")} />;
  }
  const max = Math.max(...rows.map((row) => row.share));
  return (
    <table className="w-full text-sm">
      <thead className="sr-only">
        <tr>
          <th scope="col">{t("acquisition.value")}</th>
          <th scope="col">{t("acquisition.share")}</th>
          <th scope="col">{t("stats.visitors")}</th>
          <th scope="col">{t("stats.pageviews")}</th>
        </tr>
      </thead>
      <tbody>
        {rows.map((row) => {
          const label = row.value ?? t(noneKey);
          return (
            <tr key={label}>
              <th scope="row" className="max-w-40 truncate py-2 pr-4 text-left font-normal">
                {label}
              </th>
              <td className="w-full py-2 pr-4">
                <ShareBar value={row.share} max={max} label={label} />
              </td>
              <td className="py-2 pr-4 text-right whitespace-nowrap text-foreground/80 tabular-nums">
                {formatNumber(row.visitors)} <span className="text-muted-foreground">({formatPercent(row.share)})</span>
              </td>
              <td className="py-2 text-right whitespace-nowrap text-muted-foreground tabular-nums">{formatNumber(row.pageviews)}</td>
            </tr>
          );
        })}
      </tbody>
    </table>
  );
}

const tabClass = "flex-none px-0 font-normal data-active:text-violet-600 after:bg-violet-600!";

/** Reports → Acquisition: visitors by channel, and by source and UTM parameter. */
export function AcquisitionTab({ data }: { data: AcquisitionData }) {
  const { breakdowns } = data;
  return (
    <>
      <Panel
        title={t("acquisition.channels")}
        info={<MetricInfo ids={["channel"]} label={t("acquisition.channels")} />}
        contentClassName="flex flex-1 items-center"
      >
        <DonutChart slices={channelSlices(breakdowns.channel)} />
      </Panel>
      <Panel
        title={t("acquisition.sources")}
        info={<MetricInfo ids={["acquisition-breakdowns"]} label={t("acquisition.sources")} />}
      >
        <Tabs defaultValue="source" className="gap-4">
          <TabsList variant="line" className="h-8 w-full justify-start gap-4 overflow-x-auto border-b border-border px-0">
            {breakdownTabs.map(({ dimension, labelKey }) => (
              <TabsTrigger key={dimension} value={dimension} className={tabClass}>
                {t(labelKey)}
              </TabsTrigger>
            ))}
          </TabsList>
          {breakdownTabs.map(({ dimension }) => (
            <TabsContent key={dimension} value={dimension}>
              <BreakdownList rows={breakdowns[dimension]} noneKey={dimension === "source" ? "acquisition.direct" : "acquisition.none"} />
            </TabsContent>
          ))}
        </Tabs>
      </Panel>
    </>
  );
}
