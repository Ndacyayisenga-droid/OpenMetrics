"use client";

import { MetricInfo } from "@/components/common/MetricInfo";
import { Panel } from "@/components/common/Panel";
import { niceTicks, TrendChart, type TrendSeries } from "@/components/common/TrendChart";
import type { EventPoint } from "@/lib/data/types";
import { formatCompact, t } from "@/lib/messages";

const series: TrendSeries[] = [{ key: "customEvents", get label() { return t("eventsPage.customEvents"); }, color: "var(--chart-1)" }];

/** Custom events per day, or per hour for a range of one day, in the site's timezone. */
export function EventsTrendCard({ data }: { data: readonly EventPoint[] }) {
  return (
    <Panel
      title={t("eventsPage.trend")}
      info={<MetricInfo ids={["custom-events"]} label={t("eventsPage.trend")} />}
      contentClassName="px-3">
      <TrendChart
        label={t("eventsPage.trend")}
        data={data}
        series={series}
        yTicks={niceTicks(Math.max(0, ...data.map((p) => p.customEvents)))}
        yFormat={(v) => (v === 0 ? "0" : formatCompact(v).toLowerCase())}
        className="h-72"
      />
    </Panel>
  );
}
