"use client";

import { ChartLine, Flag } from "lucide-react";
import { Area, CartesianGrid, ComposedChart, Line, ReferenceLine, XAxis, YAxis } from "recharts";
import { ChartDataTable } from "@/components/common/ChartDataTable";
import { EmptyState, InstallTrackingLink } from "@/components/common/EmptyState";
import { MetricInfo } from "@/components/common/MetricInfo";
import { Panel } from "@/components/common/Panel";
import { AnnotationsMenu } from "@/components/dashboard/AnnotationsMenu";
import { ChartContainer, ChartTooltip, type ChartConfig } from "@/components/ui/chart";
import type { ChartAnnotation, TrafficPoint } from "@/lib/data/types";
import { formatCompact, formatNumber, formatShortDate, t } from "@/lib/messages";

const chartConfig = {
  visitors: { get label() { return t("traffic.visitors"); }, color: "var(--chart-1)" },
  pageviews: { get label() { return t("traffic.pageviews"); }, color: "var(--chart-2)" },
} satisfies ChartConfig;

const axisTick = { fill: "var(--muted-foreground)", fontSize: 12 };

/** At most this many labels on the time axis. */
const MAX_TICKS = 6;

/**
 * A point with its position on the time axis (the date, or the date and hour for hourly points) and the visitors of
 * the comparison's point at the same position, if any.
 */
type ChartPoint = TrafficPoint & { x: string; previousVisitors?: number; notes?: string[] };

const pointKey = (point: TrafficPoint) => (point.time ? `${point.date}T${point.time}` : point.date);

/** "Dec 17" for a day, "14:00" for an hour on the axis; the tooltip adds the date to the hour. */
const axisLabel = (x: string) => (x.length > 10 ? x.slice(11) : formatShortDate(x));
const pointLabel = (point: { date: string; time?: string }) =>
  point.time ? `${formatShortDate(point.date)}, ${point.time}` : formatShortDate(point.date);

/** Evenly spaced axis labels, the first point always among them. */
function ticksOf(points: readonly ChartPoint[]): string[] {
  const step = Math.max(1, Math.ceil(points.length / MAX_TICKS));
  return points.filter((_, i) => i % step === 0).map((point) => point.x);
}

interface TooltipProps {
  active?: boolean;
  payload?: { payload: ChartPoint }[];
}

/**
 * The texts of the annotations at each point: a day's annotations on its point, or on its first hour for hourly points,
 * so each marks its day once.
 */
function notesByPoint(points: readonly TrafficPoint[], annotations: readonly ChartAnnotation[]): Map<number, string[]> {
  const notes = new Map<number, string[]>();
  const firstOfDay = new Map<string, number>();
  points.forEach((point, index) => {
    if (!firstOfDay.has(point.date)) firstOfDay.set(point.date, index);
  });
  for (const annotation of annotations) {
    const index = firstOfDay.get(annotation.date);
    if (index !== undefined) notes.set(index, [...(notes.get(index) ?? []), annotation.text]);
  }
  return notes;
}

function TrafficTooltip({ active, payload }: TooltipProps) {
  const point = payload?.[0]?.payload;
  if (!active || !point) return null;
  return (
    <div className="rounded-lg border border-border bg-popover px-3 py-2 text-[13px] shadow-md">
      <p className="mb-1 text-muted-foreground">{pointLabel(point)}</p>
      {point.notes?.map((note, index) => (
        <p key={index} className="mb-1 flex max-w-64 items-start gap-2">
          <Flag className="mt-0.5 size-3 shrink-0 text-violet-600" aria-hidden />
          {note}
        </p>
      ))}
      <p className="flex items-center gap-2">
        <span className="size-1.5 rounded-full bg-chart-1" aria-hidden />
        {t("traffic.visitors")}: <span className="font-medium tabular-nums">{formatNumber(point.visitors)}</span>
      </p>
      <p className="flex items-center gap-2">
        <span className="size-1.5 rounded-full bg-chart-2" aria-hidden />
        {t("traffic.pageviews")}: <span className="font-medium tabular-nums">{formatNumber(point.pageviews)}</span>
      </p>
      {point.previous && (
        <>
          <p className="mt-2 mb-1 text-muted-foreground">{t("traffic.previousAt", { date: pointLabel(point.previous) })}</p>
          <p className="flex items-center gap-2">
            <span className="w-2 border-t-2 border-dashed border-chart-1" aria-hidden />
            {t("traffic.visitors")}:{" "}
            <span className="font-medium tabular-nums">{formatNumber(point.previous.visitors)}</span>
          </p>
          <p className="flex items-center gap-2">
            <span className="w-2" aria-hidden />
            {t("traffic.pageviews")}:{" "}
            <span className="font-medium tabular-nums">{formatNumber(point.previous.pageviews)}</span>
          </p>
        </>
      )}
    </div>
  );
}

function Legend({ compared }: { compared: boolean }) {
  return (
    <ul className="flex flex-wrap items-center justify-end gap-x-4 gap-y-1 text-[13px] text-muted-foreground">
      {(Object.keys(chartConfig) as (keyof typeof chartConfig)[]).map((key) => (
        <li key={key} className="flex items-center gap-1.5">
          <span className="size-2 rounded-full" style={{ backgroundColor: chartConfig[key].color }} aria-hidden />
          {chartConfig[key].label}
        </li>
      ))}
      {compared && (
        <li className="flex items-center gap-1.5">
          <span className="w-3 border-t-2 border-dashed border-chart-1" aria-hidden />
          {t("traffic.previous", { metric: t("traffic.visitors") })}
        </li>
      )}
    </ul>
  );
}

interface TrafficOverviewCardProps {
  data: readonly TrafficPoint[];
  /** The site, to add and change annotations; without it the card shows none. */
  siteId?: string;
  /** Every annotation of the site; those in the range mark their day on the chart. */
  annotations?: readonly ChartAnnotation[];
}

/**
 * Visitors and pageviews per day, or per hour for a range of one day, in the site's timezone. With a comparison, a
 * dashed line shows its visitors at the same positions; the tooltip and the data table add its pageviews. Annotations
 * mark their day with a line; the tooltip and the data table add their texts.
 */
export function TrafficOverviewCard({ data, siteId, annotations = [] }: TrafficOverviewCardProps) {
  const notes = siteId ? notesByPoint(data, annotations) : new Map<number, string[]>();
  const points: ChartPoint[] = data.map((point, index) => ({
    ...point,
    x: pointKey(point),
    previousVisitors: point.previous?.visitors,
    notes: notes.get(index),
  }));
  const compared = data.some((point) => point.previous);
  const annotated = notes.size > 0;
  const first = data[0];
  const last = data[data.length - 1];

  return (
    <Panel
      title={t("traffic.title")}
      info={<MetricInfo ids={["visitors", "pageviews"]} label={t("traffic.title")} />}
      action={
        data.length > 0 ? (
          <div className="flex flex-wrap items-center justify-end gap-x-4 gap-y-2">
            <Legend compared={compared} />
            {siteId && first && last && (
              <AnnotationsMenu siteId={siteId} annotations={annotations} from={first.date} to={last.date} />
            )}
          </div>
        ) : undefined
      }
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
        <>
          <ChartContainer
            config={chartConfig}
            className="aspect-auto h-64 w-full fit:absolute fit:inset-x-3 fit:inset-y-0 fit:h-auto fit:w-auto"
          >
            <ComposedChart
              data={points}
              margin={{ top: 10, right: 12, bottom: 0, left: 0 }}
              title={t("traffic.title")}
              desc={t("chart.keyboardHint")}
            >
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
                dataKey="x"
                ticks={ticksOf(points)}
                tickFormatter={axisLabel}
                tickLine={false}
                axisLine={false}
                tickMargin={12}
                tick={axisTick}
              />
              <YAxis
                allowDecimals={false}
                tickFormatter={(v: number) => (v === 0 ? "0" : formatCompact(v).toLowerCase())}
                tickLine={false}
                axisLine={false}
                width={44}
                tick={axisTick}
              />
              <ChartTooltip cursor={{ stroke: "var(--border)", strokeWidth: 1 }} content={<TrafficTooltip />} />
              {points.flatMap((point) =>
                point.notes
                  ? [
                      <ReferenceLine
                        key={point.x}
                        x={point.x}
                        stroke="#7c3aed"
                        strokeDasharray="3 3"
                        strokeOpacity={0.7}
                        ifOverflow="extendDomain"
                      />,
                    ]
                  : [],
              )}
              <Area
                type="monotone"
                dataKey="pageviews"
                stroke="var(--color-pageviews)"
                strokeWidth={1.75}
                fill="url(#fill-pageviews)"
                isAnimationActive={false}
                activeDot={{ r: 4, strokeWidth: 2, stroke: "#fff" }}
              />
              {compared && (
                <Line
                  type="monotone"
                  dataKey="previousVisitors"
                  stroke="var(--color-visitors)"
                  strokeOpacity={0.6}
                  strokeWidth={1.5}
                  strokeDasharray="4 4"
                  dot={false}
                  activeDot={false}
                  isAnimationActive={false}
                />
              )}
              <Area
                type="monotone"
                dataKey="visitors"
                stroke="var(--color-visitors)"
                strokeWidth={1.75}
                fill="url(#fill-visitors)"
                isAnimationActive={false}
                activeDot={{ r: 5, strokeWidth: 2, stroke: "#fff" }}
              />
            </ComposedChart>
          </ChartContainer>
          <ChartDataTable
            caption={t("traffic.title")}
            columns={[
              t("chart.date"),
              t("traffic.visitors"),
              t("traffic.pageviews"),
              ...(compared
                ? [
                    t("traffic.previousDate"),
                    t("traffic.previous", { metric: t("traffic.visitors") }),
                    t("traffic.previous", { metric: t("traffic.pageviews") }),
                  ]
                : []),
              ...(annotated ? [t("annotations.column")] : []),
            ]}
            rows={points.map((point) => [
              pointLabel(point),
              formatNumber(point.visitors),
              formatNumber(point.pageviews),
              ...(compared
                ? point.previous
                  ? [pointLabel(point.previous), formatNumber(point.previous.visitors), formatNumber(point.previous.pageviews)]
                  : ["–", "–", "–"]
                : []),
              ...(annotated ? [point.notes?.join("; ") ?? ""] : []),
            ])}
          />
        </>
      )}
    </Panel>
  );
}
