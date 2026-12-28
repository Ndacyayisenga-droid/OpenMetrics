"use client";

import { MonitorSmartphone } from "lucide-react";
import { Cell, Pie, PieChart } from "recharts";
import { EmptyState } from "@/components/common/EmptyState";
import { MetricInfo } from "@/components/common/MetricInfo";
import { Panel } from "@/components/common/Panel";
import { FilterButton } from "@/components/filters/FilterButton";
import { ChartContainer, type ChartConfig } from "@/components/ui/chart";
import type { DeviceShare } from "@/lib/data/types";
import { formatPercent, t } from "@/lib/messages";

const chartConfig = {
  desktop: { get label() { return t("devices.desktop"); }, color: "var(--chart-1)" },
  mobile: { get label() { return t("devices.mobile"); }, color: "var(--chart-2)" },
  tablet: { get label() { return t("devices.tablet"); }, color: "var(--chart-4)" },
} satisfies ChartConfig;

export function DevicesCard({ items }: { items: readonly DeviceShare[] }) {
  return (
    <Panel
      title={t("devices.title")}
      info={<MetricInfo ids={["breakdowns"]} label={t("devices.title")} />}
      className="fit:min-h-0" contentClassName="fit:min-h-0 fit:flex-1">
      {items.length === 0 ? (
        <EmptyState icon={MonitorSmartphone} title={t("empty.noData.title")} description={t("empty.noData.text")} />
      ) : (
        <div className="flex items-center gap-8 sm:gap-12 fit:h-full">
          <ChartContainer aria-hidden config={chartConfig} className="aspect-square h-36 shrink-0 fit:h-full fit:max-h-52 fit:min-h-28">
            <PieChart accessibilityLayer={false}>
              <Pie
                // Out of the tab order: the list beside the chart has the values, and the chart is hidden from screen readers.
                rootTabIndex={-1}
                data={items as DeviceShare[]}
                dataKey="share"
                nameKey="key"
                innerRadius="80%"
                outerRadius="100%"
                startAngle={90}
                endAngle={-270}
                stroke="none"
                isAnimationActive={false}
              >
                {items.map((d) => (
                  <Cell key={d.key} fill={`var(--color-${d.key})`} />
                ))}
              </Pie>
            </PieChart>
          </ChartContainer>
          <ul className="flex flex-1 flex-col gap-5">
            {items.map((d) => (
              <li key={d.key} className="flex items-center gap-3 text-sm">
                <span className="size-2.5 rounded-full" style={{ backgroundColor: chartConfig[d.key].color }} aria-hidden />
                <span className="min-w-0 flex-1">
                  <FilterButton dimension="device" value={d.key} label={t(d.labelKey)} />
                </span>
                <span className="text-foreground/80 tabular-nums">{formatPercent(d.share)}</span>
              </li>
            ))}
          </ul>
        </div>
      )}
    </Panel>
  );
}
