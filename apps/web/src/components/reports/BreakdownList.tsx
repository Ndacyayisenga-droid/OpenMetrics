import type { LucideIcon } from "lucide-react";
import { EmptyState } from "@/components/common/EmptyState";
import { ShareBar } from "@/components/common/ShareBar";
import { FilterButton } from "@/components/filters/FilterButton";
import type { FilterDimension } from "@/lib/filters";
import type { BreakdownShare } from "@/lib/data/types";
import { formatNumber, formatPercent, t, type MessageKey } from "@/lib/messages";

/**
 * The rows of a breakdown on Reports: each value with a share bar, its visitors (and share) and its pageviews; for a
 * breakdown of visits, its visits (and share) and its visitors. With a dimension, clicking a value filters by it.
 */
export function BreakdownList({
  icon,
  rows,
  noneKey,
  emptyText,
  dimension,
}: {
  icon: LucideIcon;
  rows: readonly BreakdownShare[];
  noneKey: MessageKey;
  /** What the empty state says instead of the usual text. */
  emptyText?: string;
  /** The dimension of the rows, for click-to-filter. */
  dimension?: FilterDimension;
}) {
  if (rows.length === 0) {
    return <EmptyState icon={icon} title={t("empty.noData.title")} description={emptyText ?? t("empty.noData.text")} />;
  }
  const max = Math.max(...rows.map((row) => row.share));
  const visits = rows.some((row) => row.visits !== undefined);
  return (
    <table className="w-full text-sm">
      <thead className="sr-only">
        <tr>
          <th scope="col">{t("acquisition.value")}</th>
          <th scope="col">{t("acquisition.share")}</th>
          <th scope="col">{t(visits ? "stats.visits" : "stats.visitors")}</th>
          <th scope="col">{t(visits ? "stats.visitors" : "stats.pageviews")}</th>
        </tr>
      </thead>
      <tbody>
        {rows.map((row) => {
          const label = row.label ?? row.value ?? t(noneKey);
          return (
            <tr key={label}>
              <th scope="row" className="max-w-40 truncate py-2 pr-4 text-left font-normal">
                {dimension && row.value !== null ? <FilterButton dimension={dimension} value={row.value} label={label} /> : label}
              </th>
              <td className="w-full py-2 pr-4">
                <ShareBar value={row.share} max={max} label={label} />
              </td>
              <td className="py-2 pr-4 text-right whitespace-nowrap text-foreground/80 tabular-nums">
                {formatNumber(visits ? (row.visits ?? 0) : row.visitors)}{" "}
                <span className="text-muted-foreground">({formatPercent(row.share)})</span>
              </td>
              <td className="py-2 text-right whitespace-nowrap text-muted-foreground tabular-nums">
                {formatNumber(visits ? row.visitors : row.pageviews)}
              </td>
            </tr>
          );
        })}
      </tbody>
    </table>
  );
}
