"use client";

import { ChartLine } from "lucide-react";
import { Area, AreaChart, CartesianGrid, XAxis, YAxis } from "recharts";
import { EmptyState, InstallTrackingLink } from "@/components/common/EmptyState";
import { Panel } from "@/components/common/Panel";
import { ChartContainer, ChartTooltip, type ChartConfig } from "@/components/ui/chart";
import { traffic, type TrafficPoint } from "@/lib/dashboard-data";
import { formatCompact, formatNumber, formatShortDate, t } from "@/lib/messages";

const chartConfig = {
  visitors: { label: t("traffic.visitors"), color: "var(--chart-1)" },
  pageviews: { label: t("traffic.pageviews"), color: "var(--chart-2)" },
} satisfies ChartConfig;

const tickDates = new Set(["2026-12-02", "2026-12-09", "2026-12-16", "2026-12-23", "2026-12-30"]);
const axisTick = { fill: "var(--muted-foreground)", fontSize: 12 };

interface TooltipProps {
  active?: boolean;
  payload?: { payload: TrafficPoint }[];
}

function TrafficTooltip({ active, payload }: TooltipProps) {
  const point = payload?.[0]?.payload;
  if (!active || !point) return null;
  return (
    <div className="rounded-lg border border-border bg-popover px-3 py-2 text-[13px] shadow-md">
      <p className="mb-1 text-muted-foreground">{formatShortDate(point.date)}</p>
      <p className="flex items-center gap-2">
        <span className="size-1.5 rounded-full bg-chart-1" aria-hidden />
        {t("traffic.visitors")}: <span className="font-medium tabular-nums">{formatNumber(point.visitors)}</span>
      </p>
      <p className="flex items-center gap-2">
        <span className="size-1.5 rounded-full bg-chart-2" aria-hidden />
        {t("traffic.pageviews")}: <span className="font-medium tabular-nums">{formatNumber(point.pageviews)}</span>
      </p>
    </div>
  );
}

function Legend() {
  return (
    <ul className="flex items-center gap-4 text-[13px] text-muted-foreground">
      {(Object.keys(chartConfig) as (keyof typeof chartConfig)[]).map((key) => (
        <li key={key} className="flex items-center gap-1.5">
          <span className="size-2 rounded-full" style={{ backgroundColor: chartConfig[key].color }} aria-hidden />
          {chartConfig[key].label}
        </li>
      ))}
    </ul>
  );
}

export function TrafficOverviewCard({ data = traffic }: { data?: readonly TrafficPoint[] }) {
  const ticks = data.filter((p) => tickDates.has(p.date)).map((p) => p.date);

  return (
    <Panel
      title={t("traffic.title")}
      action={data.length > 0 ? <Legend /> : undefined}
      className="fit:min-h-0"
      contentClassName="px-3 fit:relative fit:min-h-0 fit:flex-1"
    >
      {data.length === 0 ? (
        <EmptyState
          icon={ChartLine}
          title={t("empty.noData.title")}
          description={t("empty.noEvents.text")}
          action={<InstallTrackingLink />}
          className="min-h-64"
        />
      ) : (
        <ChartContainer
          config={chartConfig}
          className="aspect-auto h-64 w-full fit:absolute fit:inset-x-3 fit:inset-y-0 fit:h-auto fit:w-auto"
        >
          <AreaChart data={data as TrafficPoint[]} margin={{ top: 10, right: 12, bottom: 0, left: 0 }}>
            <defs>
              <linearGradient id="fill-visitors" x1="0" y1="0" x2="0" y2="1">
                <stop offset="0%" stopColor="var(--color-visitors)" stopOpacity={0.1} />
                <stop offset="100%" stopColor="var(--color-visitors)" stopOpacity={0} />
              </linearGradient>
              <linearGradient id="fill-pageviews" x1="0" y1="0" x2="0" y2="1">
                <stop offset="0%" stopColor="var(--color-pageviews)" stopOpacity={0.08} />
                <stop offset="100%" stopColor="var(--color-pageviews)" stopOpacity={0} />
              </linearGradient>
            </defs>
            <CartesianGrid stroke="var(--border)" strokeOpacity={0.8} />
            <XAxis
              dataKey="date"
              ticks={ticks}
              tickFormatter={formatShortDate}
              tickLine={false}
              axisLine={false}
              tickMargin={12}
              tick={axisTick}
            />
            <YAxis
              domain={[0, 40000]}
              ticks={[0, 10000, 20000, 30000, 40000]}
              tickFormatter={(v: number) => (v === 0 ? "0" : formatCompact(v).toLowerCase())}
              tickLine={false}
              axisLine={false}
              width={44}
              tick={axisTick}
            />
            <ChartTooltip cursor={{ stroke: "var(--border)", strokeWidth: 1 }} content={<TrafficTooltip />} defaultIndex={28} />
            <Area
              type="monotone"
              dataKey="pageviews"
              stroke="var(--color-pageviews)"
              strokeWidth={1.75}
              fill="url(#fill-pageviews)"
              isAnimationActive={false}
              activeDot={{ r: 4, strokeWidth: 2, stroke: "#fff" }}
            />
            <Area
              type="monotone"
              dataKey="visitors"
              stroke="var(--color-visitors)"
              strokeWidth={1.75}
              fill="url(#fill-visitors)"
              isAnimationActive={false}
              activeDot={{ r: 5, strokeWidth: 2, stroke: "#fff" }}
            />
          </AreaChart>
        </ChartContainer>
      )}
    </Panel>
  );
}
