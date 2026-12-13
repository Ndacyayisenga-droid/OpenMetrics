"use client";

import { Panel } from "@/components/common/Panel";
import { TrendChart, TrendLegend, type TrendSeries } from "@/components/common/TrendChart";
// TODO(P1-33, #63): event counts per day from the stats API.
import { eventTrend } from "@/lib/app-data";
import { formatCompact, t } from "@/lib/messages";

const series: TrendSeries[] = [
  { key: "total", label: t("eventsPage.totalEvents"), color: "var(--chart-1)" },
  { key: "unique", label: t("eventsPage.uniqueEvents"), color: "var(--chart-2)" },
];

export function EventsTrendCard() {
  return (
    <Panel title={t("eventsPage.trend")} action={<TrendLegend series={series} />} contentClassName="px-3">
      <TrendChart
        data={eventTrend}
        series={series}
        yTicks={[0, 100000, 200000, 300000, 400000]}
        yFormat={(v) => (v === 0 ? "0" : formatCompact(v).toLowerCase())}
        defaultIndex={28}
        className="h-72"
      />
    </Panel>
  );
}
