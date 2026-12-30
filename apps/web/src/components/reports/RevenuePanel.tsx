"use client";

import { Coins } from "lucide-react";
import { EmptyState } from "@/components/common/EmptyState";
import { ChangeBadge } from "@/components/common/MetricCard";
import { MetricInfo } from "@/components/common/MetricInfo";
import { Panel } from "@/components/common/Panel";
import { niceTicks, TrendChart, TrendLegend, type TrendSeries } from "@/components/common/TrendChart";
import type { ChartAnnotation, RevenueData } from "@/lib/data/types";
import { formatLongDate, formatMoney, formatNumber, t } from "@/lib/messages";

const series: TrendSeries[] = [
  { key: "gross", get label() { return t("revenue.gross"); }, color: "var(--chart-1)" },
  { key: "refunds", get label() { return t("revenue.refunds"); }, color: "var(--chart-4)" },
];

/**
 * Reports → Conversions, Revenue: gross, refunds and net in the site's reporting currency, gross and refunds per day,
 * the totals in each original currency, and which reference rates converted them (docs/metrics.md, Revenue).
 */
export function RevenuePanel({
  data,
  annotations = [],
}: {
  data: RevenueData;
  /** The site's annotations, which mark their days on the chart. */
  annotations?: readonly ChartAnnotation[];
}) {
  const currency = data.currency;
  const info = <MetricInfo ids={["revenue"]} label={t("revenue.title")} />;
  if (!currency || data.revenueEvents + data.refundEvents === 0) {
    return (
      <Panel title={t("revenue.title")} info={info}>
        <EmptyState icon={Coins} title={t("empty.noRevenue.title")} description={t("empty.noRevenue.text")} />
      </Panel>
    );
  }
  const money = (amount: string) => formatMoney(amount, currency);
  const days = data.days.map(({ date, gross, refunds }) => ({ date, gross: Number(gross), refunds: Number(refunds) }));
  const ticks = niceTicks(Math.max(0, ...days.map((day) => Math.max(day.gross, day.refunds))));
  const unconverted = data.currencies.filter((row) => row.unconvertedEvents > 0);

  return (
    <Panel title={t("revenue.title")} info={info}>
      <dl className="grid grid-cols-1 gap-4 sm:grid-cols-3">
        {(["gross", "refunds", "net"] as const).map((key) => (
          <div key={key} className="flex flex-col gap-1">
            <dt className="text-[13px] text-muted-foreground">{t(`revenue.${key}`)}</dt>
            <dd className="flex items-baseline gap-2">
              <span className="text-2xl tabular-nums">{money(data.total[key])}</span>
              {data.change[key] !== null && (
                <span className="text-xs">
                  <ChangeBadge value={data.change[key]} lowerIsBetter={key === "refunds"} title={data.comparedWith ?? undefined} />
                </span>
              )}
            </dd>
          </div>
        ))}
      </dl>
      <p className="mt-2 text-[13px] text-muted-foreground">
        {t("revenue.events", { revenue: formatNumber(data.revenueEvents), refunds: formatNumber(data.refundEvents) })}
      </p>

      <div className="mt-6 flex flex-col gap-3">
        <TrendLegend series={series} />
        <TrendChart
          label={t("revenue.chart")}
          data={days}
          series={series}
          yTicks={ticks}
          yFormat={(value) => formatMoney(String(value), currency)}
          annotations={annotations}
        />
      </div>

      <h3 className="mt-6 mb-3 text-sm">{t("revenue.byCurrency")}</h3>
      {/* Focusable, so that keyboard users can scroll the table on narrow screens. */}
      <div className="relative -mx-2 overflow-x-auto" tabIndex={0} role="region" aria-label={t("revenue.byCurrency")}>
        <table className="w-full min-w-[32rem] text-sm">
          <caption className="sr-only">{t("revenue.byCurrency")}</caption>
          <thead>
            <tr className="text-left text-[13px] text-muted-foreground">
              <th scope="col" className="px-2 pb-3 font-normal">{t("revenue.currency")}</th>
              <th scope="col" className="px-2 pb-3 text-right font-normal">{t("revenue.gross")}</th>
              <th scope="col" className="px-2 pb-3 text-right font-normal">{t("revenue.refunds")}</th>
              <th scope="col" className="px-2 pb-3 text-right font-normal">{t("revenue.net")}</th>
              <th scope="col" className="px-2 pb-3 text-right font-normal">{t("revenue.eventCount")}</th>
            </tr>
          </thead>
          <tbody className="divide-y divide-border">
            {data.currencies.map((row) => (
              <tr key={row.currency}>
                <th scope="row" className="px-2 py-3 text-left font-mono font-normal">{row.currency}</th>
                <td className="px-2 py-3 text-right tabular-nums">{formatMoney(row.gross, row.currency)}</td>
                <td className="px-2 py-3 text-right tabular-nums">{formatMoney(row.refunds, row.currency)}</td>
                <td className="px-2 py-3 text-right tabular-nums">{formatMoney(row.net, row.currency)}</td>
                <td className="px-2 py-3 text-right tabular-nums">{formatNumber(row.revenueEvents + row.refundEvents)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>

      <div className="mt-4 flex flex-col gap-1 text-[13px] text-muted-foreground">
        <p>
          {data.rates
            ? t("revenue.rates", { currency, from: formatLongDate(data.rates.from), to: formatLongDate(data.rates.to) })
            : t("revenue.noConversion", { currency })}
        </p>
        {unconverted.map((row) => (
          <p key={row.currency} className="text-amber-800">
            {t("revenue.unconverted", { count: formatNumber(row.unconvertedEvents), currency: row.currency })}
          </p>
        ))}
        <p>{t("revenue.notAccounting")}</p>
      </div>
    </Panel>
  );
}
