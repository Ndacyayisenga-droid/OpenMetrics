"use client";

import { Bar, BarChart, CartesianGrid, XAxis, YAxis } from "recharts";
import { ChartDataTable } from "@/components/common/ChartDataTable";
import { ChartContainer, ChartTooltip, ChartTooltipContent, type ChartConfig } from "@/components/ui/chart";
import type { UsageMonth } from "@/lib/data/types";
import { formatCompact, formatMonth, formatNumber, t } from "@/lib/messages";

const chartConfig = {
  events: { get label() { return t("billingPage.billableEvents"); }, color: "#8b5cf6" },
} satisfies ChartConfig;

const axisTick = { fill: "var(--muted-foreground)", fontSize: 12 };

/** Billable events per month. */
export function UsageHistoryChart({ history }: { history: readonly UsageMonth[] }) {
  return (
    <>
      <ChartContainer config={chartConfig} className="aspect-auto h-44 w-full">
        <BarChart
          data={history as UsageMonth[]}
          margin={{ top: 8, right: 4, bottom: 0, left: 0 }}
          title={t("billingPage.history")}
          desc={t("chart.keyboardHint")}
        >
          <defs>
            <linearGradient id="bar-fill" x1="0" y1="0" x2="0" y2="1">
              <stop offset="0" stopColor="#8b5cf6" stopOpacity={0.85} />
              <stop offset="1" stopColor="#a78bfa" stopOpacity={0.55} />
            </linearGradient>
          </defs>
          <CartesianGrid vertical={false} stroke="var(--border)" />
          <XAxis dataKey="month" tickFormatter={formatMonth} tickLine={false} axisLine={false} tickMargin={10} tick={axisTick} />
          <YAxis
            allowDecimals={false}
            tickFormatter={(v: number) => (v === 0 ? "0" : formatCompact(v))}
            tickLine={false}
            axisLine={false}
            width={40}
            tick={axisTick}
          />
          <ChartTooltip
            cursor={{ fill: "var(--muted)", opacity: 0.6 }}
            content={<ChartTooltipContent labelFormatter={(v) => formatMonth(String(v))} />}
          />
          <Bar dataKey="events" fill="url(#bar-fill)" radius={[4, 4, 0, 0]} maxBarSize={28} isAnimationActive={false} />
        </BarChart>
      </ChartContainer>
      <ChartDataTable
        caption={t("billingPage.history")}
        columns={[t("chart.month"), t("billingPage.billableEventsColumn")]}
        rows={history.map((month) => [formatMonth(month.month), formatNumber(month.events)])}
      />
    </>
  );
}
