"use client";

import { useId } from "react";
import { ChartLine, Flag } from "lucide-react";
import { Area, CartesianGrid, ComposedChart, Line, ReferenceLine, XAxis, YAxis } from "recharts";
import { ChartDataTable } from "@/components/common/ChartDataTable";
import { EmptyState } from "@/components/common/EmptyState";
import { ChartContainer, ChartTooltip, type ChartConfig } from "@/components/ui/chart";
import { notesByPoint } from "@/lib/annotation-notes";
import type { ChartAnnotation } from "@/lib/data/types";
import { formatShortDate, t } from "@/lib/messages";
import { cn } from "@/lib/utils";

export interface TrendSeries {
  key: string;
  label: string;
  color: string;
  type?: "area" | "line";
  axis?: "left" | "right";
  format?: (value: number) => string;
}

interface TrendChartProps<T extends { date: string }> {
  /** The chart's name for screen readers, usually the title of its card; also the caption of its table. */
  label: string;
  data: readonly T[];
  series: TrendSeries[];
  yTicks: number[];
  yFormat: (value: number) => string;
  rightTicks?: number[];
  rightFormat?: (value: number) => string;
  defaultIndex?: number;
  className?: string;
  /** The site's annotations: those in the range mark their day with a line, and are in the tooltip and the table. */
  annotations?: readonly ChartAnnotation[];
}

const axisTick = { fill: "var(--muted-foreground)", fontSize: 12 };

/** "Dec 17" for a date; "14:00" for a local date and hour (YYYY-MM-DDTHH:mm) on the axis, with the date in the tooltip. */
const axisLabel = (x: string) => (x.length > 10 ? x.slice(11) : formatShortDate(x));
const tooltipLabel = (x: string) => (x.length > 10 ? `${formatShortDate(x.slice(0, 10))}, ${x.slice(11)}` : formatShortDate(x));

/** Ticks from 0 in `count` equal steps of 1, 2 or 5 times a power of ten (at least 1), the last one at or above `max`. */
export function niceTicks(max: number, count = 4): number[] {
  const rough = Math.max(max / count, 1);
  const power = 10 ** Math.floor(Math.log10(rough));
  const step = ([1, 2, 5, 10].find((m) => m * power >= rough) ?? 10) * power;
  return Array.from({ length: count + 1 }, (_, i) => i * step);
}

/** The series' names with their colors: a dot for an area, a dashed stroke for a line. */
export function TrendLegend({ series }: { series: Pick<TrendSeries, "key" | "label" | "color" | "type">[] }) {
  return (
    <ul className="flex items-center gap-4 text-[13px] text-muted-foreground">
      {series.map((s) => (
        <li key={s.key} className="flex items-center gap-1.5">
          {s.type === "line" ? (
            <span className="w-3 border-t-2 border-dashed" style={{ borderColor: s.color }} aria-hidden />
          ) : (
            <span className="size-2 rounded-full" style={{ backgroundColor: s.color }} aria-hidden />
          )}
          {s.label}
        </li>
      ))}
    </ul>
  );
}

/**
 * Time-series chart (areas and/or lines) with a light, consistent style. `date` is a local date, or a local date and
 * hour (YYYY-MM-DDTHH:mm) for hourly points. A point without a series' value (a comparison shorter than the range)
 * leaves the series out of its tooltip and shows "–" in the data table.
 */
export function TrendChart<T extends { date: string }>({
  data,
  series,
  yTicks,
  yFormat,
  rightTicks,
  rightFormat,
  defaultIndex,
  className,
  label,
  annotations = [],
}: TrendChartProps<T>) {
  const uid = useId().replace(/:/g, "");
  if (data.length === 0) {
    return (
      <EmptyState
        icon={ChartLine}
        title={t("empty.noData.title")}
        description={t("empty.noData.text")}
        className={cn("h-60", className)}
      />
    );
  }
  const config = Object.fromEntries(series.map((s) => [s.key, { label: s.label, color: s.color }])) as ChartConfig;
  const first = data[0]?.date;
  const last = data[data.length - 1]?.date;
  const ticks = data.filter((_, i) => i % 7 === 1).map((d) => d.date);
  const hasRight = series.some((s) => s.axis === "right");
  const notes = notesByPoint(data, annotations);

  const format = (s: TrendSeries) => s.format ?? ((v: number) => v.toLocaleString("en-US"));

  return (
    <>
      <ChartContainer config={config} className={cn("aspect-auto h-60 w-full", className)}>
        <ComposedChart
          data={data as T[]}
          margin={{ top: 10, right: hasRight ? 0 : 12, bottom: 0, left: 0 }}
          title={label}
          desc={t("chart.keyboardHint")}
        >
          <defs>
            {series.map((s) => (
              <linearGradient key={s.key} id={`${uid}-${s.key}`} x1="0" y1="0" x2="0" y2="1">
                <stop offset="0%" stopColor={s.color} stopOpacity={0.1} />
                <stop offset="100%" stopColor={s.color} stopOpacity={0} />
              </linearGradient>
            ))}
          </defs>
          <CartesianGrid stroke="var(--border)" strokeOpacity={0.8} />
          <XAxis
            dataKey="date"
            ticks={ticks.length ? ticks : [first, last].filter(Boolean) as string[]}
            tickFormatter={axisLabel}
            tickLine={false}
            axisLine={false}
            tickMargin={12}
            tick={axisTick}
          />
          <YAxis
            yAxisId="left"
            domain={[yTicks[0], yTicks[yTicks.length - 1]]}
            ticks={yTicks}
            tickFormatter={yFormat}
            tickLine={false}
            axisLine={false}
            width={44}
            tick={axisTick}
          />
          {hasRight && rightTicks && (
            <YAxis
              yAxisId="right"
              orientation="right"
              domain={[rightTicks[0], rightTicks[rightTicks.length - 1]]}
              ticks={rightTicks}
              tickFormatter={rightFormat}
              tickLine={false}
              axisLine={false}
              width={40}
              tick={axisTick}
            />
          )}
          <ChartTooltip
            cursor={{ stroke: "var(--border)", strokeWidth: 1 }}
            defaultIndex={defaultIndex}
            content={({ active, payload }) => {
              const point = payload?.[0]?.payload as Record<string, number | string> | undefined;
              if (!active || !point) return null;
              const pointNotes = notes.get(data.findIndex((d) => d.date === point.date));
              return (
                <div className="rounded-lg border border-border bg-popover px-3 py-2 text-[13px] shadow-md">
                  <p className="mb-1 text-muted-foreground">{tooltipLabel(String(point.date))}</p>
                  {pointNotes?.map((note, index) => (
                    <p key={index} className="mb-1 flex max-w-64 items-start gap-2">
                      <Flag className="mt-0.5 size-3 shrink-0 text-violet-600" aria-hidden />
                      {note}
                    </p>
                  ))}
                  {series.filter((s) => point[s.key] !== undefined).map((s) => (
                    <p key={s.key} className="flex items-center gap-2">
                      <span className="size-1.5 rounded-full" style={{ backgroundColor: s.color }} aria-hidden />
                      {s.label}:{" "}
                      <span className="font-medium tabular-nums">
                        {format(s)(Number(point[s.key]))}
                      </span>
                    </p>
                  ))}
                </div>
              );
            }}
          />
          {[...notes.keys()].map((index) => (
            <ReferenceLine
              key={`note-${data[index]!.date}`}
              yAxisId="left"
              x={data[index]!.date}
              stroke="#7c3aed"
              strokeDasharray="3 3"
              strokeOpacity={0.7}
              ifOverflow="extendDomain"
            />
          ))}
          {series.map((s) =>
            s.type === "line" ? (
              <Line
                key={s.key}
                yAxisId={s.axis ?? "left"}
                type="monotone"
                dataKey={s.key}
                stroke={s.color}
                strokeWidth={1.5}
                strokeDasharray="4 3"
                dot={false}
                isAnimationActive={false}
                activeDot={{ r: 4, strokeWidth: 2, stroke: "#fff" }}
              />
            ) : (
              <Area
                key={s.key}
                yAxisId={s.axis ?? "left"}
                type="monotone"
                dataKey={s.key}
                stroke={s.color}
                strokeWidth={1.75}
                fill={`url(#${uid}-${s.key})`}
                isAnimationActive={false}
                activeDot={{ r: 4, strokeWidth: 2, stroke: "#fff" }}
              />
            ),
          )}
        </ComposedChart>
      </ChartContainer>
      <ChartDataTable
        caption={label}
        columns={[t("chart.date"), ...series.map((s) => s.label), ...(notes.size > 0 ? [t("annotations.column")] : [])]}
        rows={data.map((point, index) => [
          tooltipLabel(point.date),
          ...series.map((s) => {
            const value = (point as Record<string, unknown>)[s.key];
            return value === undefined ? "–" : format(s)(Number(value));
          }),
          ...(notes.size > 0 ? [notes.get(index)?.join("; ") ?? ""] : []),
        ])}
      />
    </>
  );
}
