"use client";

import { ChartPie } from "lucide-react";
import { Cell, Pie, PieChart } from "recharts";
import { EmptyState } from "@/components/common/EmptyState";
import { ChartContainer, type ChartConfig } from "@/components/ui/chart";
import { formatPercent, t } from "@/lib/messages";

export interface DonutSlice {
  key: string;
  label: string;
  share: number;
  color: string;
}

/** Thin donut with a legend on the right. */
export function DonutChart({ slices }: { slices: DonutSlice[] }) {
  if (slices.every((s) => s.share === 0)) {
    return <EmptyState icon={ChartPie} title={t("empty.noData.title")} description={t("empty.noData.text")} />;
  }
  const config = Object.fromEntries(slices.map((s) => [s.key, { label: s.label, color: s.color }])) as ChartConfig;
  return (
    <div className="flex items-center gap-8 sm:gap-10">
      <ChartContainer aria-hidden config={config} className="aspect-square h-36 shrink-0">
        <PieChart accessibilityLayer={false}>
          <Pie
            // Out of the tab order: the list beside the chart has the values, and the chart is hidden from screen readers.
            rootTabIndex={-1}
            data={slices}
            dataKey="share"
            nameKey="key"
            innerRadius="78%"
            outerRadius="100%"
            startAngle={90}
            endAngle={-270}
            stroke="none"
            paddingAngle={1}
            isAnimationActive={false}
          >
            {slices.map((s) => (
              <Cell key={s.key} fill={s.color} />
            ))}
          </Pie>
        </PieChart>
      </ChartContainer>
      <ul className="flex flex-1 flex-col gap-4">
        {slices.map((s) => (
          <li key={s.key} className="flex items-center gap-3 text-sm">
            <span className="size-2.5 rounded-full" style={{ backgroundColor: s.color }} aria-hidden />
            <span className="flex-1">{s.label}</span>
            <span className="text-foreground/80 tabular-nums">{formatPercent(s.share)}</span>
          </li>
        ))}
      </ul>
    </div>
  );
}
