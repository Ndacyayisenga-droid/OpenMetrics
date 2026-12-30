"use client";

import { MetricInfo } from "@/components/common/MetricInfo";
import { Panel } from "@/components/common/Panel";
import { niceTicks, TrendChart, TrendLegend, type TrendSeries } from "@/components/common/TrendChart";
import type { ChartAnnotation, EventPoint } from "@/lib/data/types";
import { formatCompact, t } from "@/lib/messages";

const current: TrendSeries = {
  key: "customEvents",
  get label() {
    return t("eventsPage.customEvents");
  },
  color: "var(--chart-1)",
};
const previous: TrendSeries = {
  key: "previousCustomEvents",
  get label() {
    return t("traffic.previous", { metric: t("eventsPage.customEvents") });
  },
  color: "var(--chart-1)",
  type: "line",
};

/**
 * Custom events per day, or per hour for a range of one day, in the site's timezone; with a comparison, a dashed line
 * gives the comparison's custom events at the same positions. The site's annotations mark their days.
 */
export function EventsTrendCard({
  data,
  annotations = [],
}: {
  data: readonly EventPoint[];
  annotations?: readonly ChartAnnotation[];
}) {
  const compared = data.some((p) => p.previousCustomEvents !== undefined);
  const series = compared ? [current, previous] : [current];
  return (
    <Panel
      title={t("eventsPage.trend")}
      info={<MetricInfo ids={compared ? ["custom-events", "comparison"] : ["custom-events"]} label={t("eventsPage.trend")} />}
      action={compared ? <TrendLegend series={series} /> : undefined}
      contentClassName="px-3">
      <TrendChart
        label={t("eventsPage.trend")}
        data={data}
        series={series}
        yTicks={niceTicks(Math.max(0, ...data.flatMap((p) => [p.customEvents, p.previousCustomEvents ?? 0])))}
        yFormat={(v) => (v === 0 ? "0" : formatCompact(v).toLowerCase())}
        className="h-72"
        annotations={annotations}
      />
    </Panel>
  );
}
