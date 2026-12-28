import { Globe } from "lucide-react";
import { EmptyState } from "@/components/common/EmptyState";
import { MetricInfo } from "@/components/common/MetricInfo";
import { Panel } from "@/components/common/Panel";
import { ShareBar } from "@/components/common/ShareBar";
import { WorldMap } from "@/components/dashboard/WorldMap";
import { FilterButton } from "@/components/filters/FilterButton";
import type { CountryShare } from "@/lib/data/types";
import { formatPercent, t } from "@/lib/messages";

const info = () => <MetricInfo ids={["locations"]} label={t("countries.title")} />;

export function CountryCard({ items }: { items: readonly CountryShare[] }) {
  const shares = Object.fromEntries(
    items.filter((c) => c.isoNumeric).map((c) => [c.isoNumeric as string, c.share]),
  );

  if (items.length === 0) {
    return (
      <Panel title={t("countries.title")} info={info()} className="fit:min-h-0" contentClassName="fit:min-h-0 fit:flex-1">
        <EmptyState icon={Globe} title={t("empty.noData.title")} description={t("empty.noData.text")} />
      </Panel>
    );
  }

  return (
    <Panel
      title={t("countries.title")}
      info={info()}
      action={<Attribution />}
      className="fit:min-h-0"
      contentClassName="grid items-center gap-8 sm:grid-cols-[1fr_12rem] fit:min-h-0 fit:flex-1"
    >
      <div className="flex h-full min-h-0 items-center justify-center">
        <WorldMap shares={shares} label={t("countries.title")} />
      </div>
      <ul className="flex flex-col gap-4 fit:h-full fit:justify-evenly fit:gap-1.5 compact:gap-1">
        {items.map((c) => {
          const name = c.isoNumeric ? c.name : t("countries.others");
          return (
            <li key={name} className="grid grid-cols-[1fr_auto] items-center gap-x-4 gap-y-2 fit:gap-y-1.5 compact:gap-y-1">
              <span className="min-w-0 text-sm">
                {c.code ? <FilterButton dimension="country" value={c.code} label={name} /> : name}
              </span>
              <span className="row-span-2 text-sm text-foreground/80 tabular-nums">{formatPercent(c.share)}</span>
              <ShareBar value={c.share} max={40} label={name} className="max-w-32" />
            </li>
          );
        })}
      </ul>
    </Panel>
  );
}

/**
 * Countries come from DB-IP Country Lite, licensed under CC BY 4.0, which requires this link wherever its
 * data is shown (services/backend/README.md, "Container image").
 */
function Attribution() {
  return (
    <a
      href="https://db-ip.com"
      target="_blank"
      rel="noopener noreferrer"
      className="text-xs text-muted-foreground hover:underline"
    >
      {t("countries.attribution")}
    </a>
  );
}
