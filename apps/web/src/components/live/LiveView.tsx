"use client";

import { useEffect, useState } from "react";
import { Bar, BarChart, CartesianGrid, XAxis, YAxis } from "recharts";
import { ChartDataTable } from "@/components/common/ChartDataTable";
import { MetricInfo } from "@/components/common/MetricInfo";
import { Panel } from "@/components/common/Panel";
import { ChartContainer, ChartTooltip, type ChartConfig } from "@/components/ui/chart";
import { refreshLive } from "@/lib/data/live-actions";
import type { LiveData } from "@/lib/data/types";
import { formatClock, formatNumber, t } from "@/lib/messages";

/** How often the numbers refresh. The API caches them for up to 5 seconds and asks for no more than one call per 5. */
export const LIVE_REFRESH_MS = 5_000;

const chartConfig = { pageviews: { get label() { return t("traffic.pageviews"); }, color: "var(--chart-2)" } } satisfies ChartConfig;

const axisTick = { fill: "var(--muted-foreground)", fontSize: 12 };

interface LiveViewProps {
  siteId: string;
  /** The environment whose activity shows; production if omitted. */
  environment?: string;
  /** The site's IANA timezone: minutes show on its clock, like every other report. */
  /** The valid `filter` parameters of the page, applied to every refresh. */
  filter?: string[];
  timezone: string;
  /** The server's first reading; null when it could not be read. */
  initial: LiveData | null;
}

/**
 * The live page: visitors now, pageviews per minute, and the top pages and sources of the last 30 minutes, refreshed
 * every few seconds while the tab is visible.
 */
export function LiveView({ siteId, environment, filter, timezone, initial }: LiveViewProps) {
  const [data, setData] = useState(initial);
  const [hidden, setHidden] = useState(false);

  useEffect(() => {
    let stopped = false;
    const refresh = async () => {
      setHidden(document.hidden);
      if (document.hidden) return;
      const next = await refreshLive(siteId, environment, filter).catch(() => null);
      if (!stopped) setData(next);
    };
    const timer = setInterval(refresh, LIVE_REFRESH_MS);
    document.addEventListener("visibilitychange", refresh);
    return () => {
      stopped = true;
      clearInterval(timer);
      document.removeEventListener("visibilitychange", refresh);
    };
  }, [siteId, environment, filter]);

  const clock = (iso: string) => formatClock(iso, timezone);
  const minutes = data?.minutes.map((minute) => ({ ...minute, label: clock(minute.minute) })) ?? [];
  const quiet = data !== null && data.minutes.every((minute) => minute.pageviews === 0 && minute.visitors === 0);

  return (
    <div className="flex flex-col gap-5">
      <section className="flex flex-wrap items-center gap-x-6 gap-y-2">
        <p className="flex items-baseline gap-3">
          <span className="relative flex size-2.5 self-center" aria-hidden>
            {data?.visitorsNow ? (
              <span className="absolute inline-flex size-full animate-ping rounded-full bg-violet-500 opacity-40" />
            ) : null}
            <span className="relative inline-flex size-2.5 rounded-full bg-violet-500" />
          </span>
          <span className="text-4xl font-medium tabular-nums">
            {data ? formatNumber(data.visitorsNow) : "–"}
          </span>
          <span className="text-muted-foreground">{t("visitorsNow.label")}</span>
          <MetricInfo ids={["visitors-now"]} label={t("glossary.visitors-now.term")} />
        </p>
        <p className="text-[13px] text-muted-foreground" role={data ? undefined : "alert"}>
          {hidden
            ? t("livePage.paused")
            : data
              ? t("livePage.updated", { time: formatClock(data.asOf, timezone, true) })
              : t("livePage.unavailable")}
        </p>
      </section>

      {quiet && <p className="text-sm text-muted-foreground">{t("livePage.quiet")}</p>}

      <Panel title={t("livePage.minutes")} info={<MetricInfo ids={["live-activity"]} label={t("livePage.minutes")} />} contentClassName="px-3">
        <ChartContainer config={chartConfig} className="aspect-auto h-56 w-full">
          <BarChart data={minutes} margin={{ top: 10, right: 12, bottom: 0, left: 0 }} title={t("livePage.minutes")}>
            <CartesianGrid stroke="var(--border)" strokeOpacity={0.8} vertical={false} />
            <XAxis
              dataKey="label"
              interval={4}
              tickLine={false}
              axisLine={false}
              tickMargin={12}
              tick={axisTick}
            />
            <YAxis allowDecimals={false} tickLine={false} axisLine={false} width={36} tick={axisTick} />
            <ChartTooltip
              cursor={{ fill: "var(--muted)" }}
              content={({ active, payload }) => {
                const point = payload?.[0]?.payload as (typeof minutes)[number] | undefined;
                if (!active || !point) return null;
                return (
                  <div className="rounded-lg border border-border bg-popover px-3 py-2 text-[13px] shadow-md">
                    <p className="mb-1 text-muted-foreground">{point.label}</p>
                    <p>
                      {t("traffic.pageviews")}: <span className="font-medium tabular-nums">{formatNumber(point.pageviews)}</span>
                    </p>
                    <p>
                      {t("traffic.visitors")}: <span className="font-medium tabular-nums">{formatNumber(point.visitors)}</span>
                    </p>
                  </div>
                );
              }}
            />
            <Bar dataKey="pageviews" fill="var(--color-pageviews)" radius={[3, 3, 0, 0]} isAnimationActive={false} />
          </BarChart>
        </ChartContainer>
        <ChartDataTable
          caption={t("livePage.minutes")}
          columns={[t("livePage.minute"), t("traffic.pageviews"), t("traffic.visitors")]}
          rows={minutes.map((minute) => [minute.label, formatNumber(minute.pageviews), formatNumber(minute.visitors)])}
        />
      </Panel>

      <section className="grid gap-5 lg:grid-cols-2">
        <Panel title={t("livePage.pages")} info={<MetricInfo ids={["live-activity"]} label={t("livePage.pages")} />}>
          <LiveTable
            caption={t("livePage.pages")}
            columns={[t("livePage.page"), t("traffic.visitors"), t("traffic.pageviews")]}
            rows={(data?.pages ?? []).map((page) => [page.page, formatNumber(page.visitors), formatNumber(page.pageviews)])}
          />
        </Panel>
        <Panel title={t("livePage.sources")} info={<MetricInfo ids={["live-activity"]} label={t("livePage.sources")} />}>
          <LiveTable
            caption={t("livePage.sources")}
            columns={[t("livePage.source"), t("traffic.visitors")]}
            rows={(data?.sources ?? []).map((source) => [source.source ?? t("livePage.direct"), formatNumber(source.visitors)])}
          />
        </Panel>
      </section>
    </div>
  );
}

/** A visible table: the first column names the row, the others are numbers. */
function LiveTable({ caption, columns, rows }: { caption: string; columns: string[]; rows: string[][] }) {
  if (rows.length === 0) return <p className="text-sm text-muted-foreground">{t("livePage.quiet")}</p>;
  return (
    <table className="w-full text-sm">
      <caption className="sr-only">{caption}</caption>
      <thead>
        <tr className="text-[13px] text-muted-foreground">
          {columns.map((column, index) => (
            <th key={column} scope="col" className={index === 0 ? "pb-2 text-left font-normal" : "pb-2 text-right font-normal"}>
              {column}
            </th>
          ))}
        </tr>
      </thead>
      <tbody>
        {rows.map(([name, ...values]) => (
          <tr key={name} className="border-t border-border">
            <th scope="row" className="max-w-0 truncate py-2 pr-3 text-left font-normal" title={name}>
              {name}
            </th>
            {values.map((value, index) => (
              <td key={index} className="w-24 py-2 text-right tabular-nums">
                {value}
              </td>
            ))}
          </tr>
        ))}
      </tbody>
    </table>
  );
}
