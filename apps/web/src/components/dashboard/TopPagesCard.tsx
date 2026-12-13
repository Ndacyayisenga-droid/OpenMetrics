import { Panel, ViewAllLink } from "@/components/common/Panel";
import { ShareBar } from "@/components/common/ShareBar";
import { topPages } from "@/lib/dashboard-data";
import { formatPercent, t } from "@/lib/messages";

export function TopPagesCard() {
  return (
    <Panel
      title={t("topPages.title")}
      action={<ViewAllLink href="/reports" />}
      className="fit:min-h-0"
      contentClassName="fit:min-h-0 fit:flex-1"
    >
      <ul className="flex flex-col gap-4 fit:h-full fit:justify-around fit:gap-1">
        {topPages.map((page) => (
          <li key={page.path} className="grid grid-cols-[6rem_1fr_3.5rem] items-center gap-4">
            <span className="truncate text-sm">{page.path}</span>
            <ShareBar value={page.share} max={40} label={page.path} />
            <span className="text-right text-sm text-foreground/80 tabular-nums">{formatPercent(page.share)}</span>
          </li>
        ))}
      </ul>
    </Panel>
  );
}
