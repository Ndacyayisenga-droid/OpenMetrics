"use client";

import { DeletionsCard } from "@/components/settings/data/DeletionsCard";
import { ExportsCard, exportIsOpen } from "@/components/settings/data/ExportsCard";
import { ImportsCard, importIsOpen } from "@/components/settings/data/ImportsCard";
import { SchedulesCard } from "@/components/settings/data/SchedulesCard";
import { useRefreshWhile } from "@/components/settings/data/shared";
import type { DataManagement } from "@/lib/data/data-management";
import { t } from "@/lib/messages";

/**
 * Settings → Data (docs/ARCHITECTURE.md section 12): the current website's exports, export schedules, imports and data
 * deletions in one place, with their state. Owners and admins start them; other members see them. While an export or
 * import is open the lists reload every few seconds.
 */
export function DataSettings({
  data,
  siteName,
  canManage,
}: {
  data: DataManagement | undefined;
  siteName?: string;
  canManage: boolean;
}) {
  const open = !!data && (!!data.exports?.some(exportIsOpen) || !!data.imports?.some(importIsOpen));
  useRefreshWhile(open);
  if (!data) return <p className="text-sm text-muted-foreground">{t("dataSettings.noSite")}</p>;
  const { siteId, today, environments } = data;
  return (
    <div className="flex flex-col gap-5">
      <div className="flex flex-col gap-1 text-[13px] text-muted-foreground">
        <p>{t("dataSettings.site", { name: siteName ?? "" })}</p>
        {!canManage && <p className="text-foreground">{t("dataSettings.readOnly")}</p>}
      </div>
      <div className="grid grid-cols-1 gap-5 xl:grid-cols-2">
        <div className="flex flex-col gap-5">
          <ExportsCard siteId={siteId} today={today} environments={environments} exports={data.exports} canManage={canManage} />
          <SchedulesCard siteId={siteId} environments={environments} schedules={data.schedules} canManage={canManage} />
        </div>
        <div className="flex flex-col gap-5">
          <ImportsCard siteId={siteId} environments={environments} imports={data.imports} canManage={canManage} />
          <DeletionsCard
            siteId={siteId}
            today={today}
            environments={environments}
            deletions={data.deletions}
            canManage={canManage}
          />
        </div>
      </div>
    </div>
  );
}
