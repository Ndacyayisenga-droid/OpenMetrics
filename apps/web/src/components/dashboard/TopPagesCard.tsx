import { FileText } from "lucide-react";
import { EmptyState } from "@/components/common/EmptyState";
import { MetricInfo } from "@/components/common/MetricInfo";
import { Panel, ViewAllLink } from "@/components/common/Panel";
import { ShareBar } from "@/components/common/ShareBar";
import { FilterButton } from "@/components/filters/FilterButton";
import type { PageShare } from "@/lib/data/types";
import { formatPercent, t } from "@/lib/messages";

export function TopPagesCard({ pages }: { pages: readonly PageShare[] }) {
  return (
    <Panel
      title={t("topPages.title")}
      info={<MetricInfo ids={["breakdowns"]} label={t("topPages.title")} />}
      action={<ViewAllLink href="/reports" />}
      className="fit:min-h-0"
      contentClassName="fit:min-h-0 fit:flex-1"
    >
      {pages.length === 0 ? (
        <EmptyState icon={FileText} title={t("empty.noData.title")} description={t("empty.noData.text")} />
      ) : (
        <ul className="flex flex-col gap-4 fit:h-full fit:justify-around fit:gap-1">
          {pages.map((page) => (
            <li key={page.path} className="grid grid-cols-[6rem_1fr_3.5rem] items-center gap-4">
              <span className="min-w-0 truncate text-sm">
                <FilterButton dimension="page" value={page.path} label={page.path} />
              </span>
              <ShareBar value={page.share} max={40} label={page.path} />
              <span className="text-right text-sm text-foreground/80 tabular-nums">{formatPercent(page.share)}</span>
            </li>
          ))}
        </ul>
      )}
    </Panel>
  );
}
