import { ChartBar } from "lucide-react";
import { EmptyState } from "@/components/common/EmptyState";
import { MetricInfo } from "@/components/common/MetricInfo";
import { Panel } from "@/components/common/Panel";
import { ShareBar } from "@/components/common/ShareBar";
import type { EventCount } from "@/lib/data/types";
import { formatNumber, formatPercent, t } from "@/lib/messages";

/** Custom events and visitors by event name, the most first. `more` says that the API has further names. */
export function EventBreakdown({ names, more = false }: { names: readonly EventCount[]; more?: boolean }) {
  const max = Math.max(0, ...names.map((n) => n.share));
  return (
    <Panel
      title={t("eventsPage.breakdown")}
      info={<MetricInfo ids={["custom-events-by-name"]} label={t("eventsPage.breakdown")} />}
    >
      {names.length === 0 ? (
        <EmptyState icon={ChartBar} title={t("empty.noData.title")} description={t("empty.noData.text")} />
      ) : (
        <table className="w-full text-sm">
          <thead className="text-left text-[13px] text-muted-foreground">
            <tr>
              <th scope="col" className="pb-3 font-normal">{t("eventsPage.colName")}</th>
              <th scope="col" className="pb-3 text-right font-normal">{t("eventsPage.customEvents")}</th>
              <th scope="col" className="pb-3 text-right font-normal">{t("eventsPage.visitors")}</th>
            </tr>
          </thead>
          <tbody>
            {names.map((n) => (
              <tr key={n.name} className="border-t border-border/60">
                <th scope="row" className="py-2.5 pr-4 text-left font-normal">
                  <span className="block truncate">{n.name}</span>
                  <ShareBar value={n.share} max={max} label={n.name} className="mt-1.5 max-w-48" indicatorClassName="bg-violet-500/80" />
                </th>
                <td className="py-2.5 text-right tabular-nums">
                  {formatNumber(n.customEvents)} <span className="text-muted-foreground">({formatPercent(n.share)})</span>
                </td>
                <td className="py-2.5 pl-4 text-right tabular-nums">{formatNumber(n.visitors)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
      {more && <p className="mt-3 text-[13px] text-muted-foreground">{t("eventsPage.moreNames", { count: names.length })}</p>}
    </Panel>
  );
}
