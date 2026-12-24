"use client";

import { AppWindow } from "lucide-react";
import { EmptyState } from "@/components/common/EmptyState";
import { MetricInfo } from "@/components/common/MetricInfo";
import { Panel } from "@/components/common/Panel";
import { ShareBar } from "@/components/common/ShareBar";
import { FilterButton } from "@/components/filters/FilterButton";
import { Tabs, TabsContent, TabsList, TabsTrigger } from "@/components/ui/tabs";
import type { ValueShare } from "@/lib/data/types";
import { formatPercent, t } from "@/lib/messages";

function ShareList({ items, dimension }: { items: readonly ValueShare[]; dimension: "browser" | "os" }) {
  if (items.length === 0) {
    return <EmptyState icon={AppWindow} title={t("empty.noData.title")} description={t("empty.noData.text")} />;
  }
  const max = Math.max(...items.map((i) => i.share));
  return (
    <ul className="flex flex-col gap-4 fit:h-full fit:justify-around fit:gap-1">
      {items.map((item) => {
        const label = item.value ?? t("browsers.unknown");
        return (
          <li key={label} className="grid grid-cols-[6rem_1fr_3.5rem] items-center gap-4">
            <span className="min-w-0 truncate text-sm">
              {item.value !== null ? <FilterButton dimension={dimension} value={item.value} label={label} /> : label}
            </span>
            <ShareBar value={item.share} max={max} label={label} />
            <span className="text-right text-sm text-foreground/80 tabular-nums">{formatPercent(item.share)}</span>
          </li>
        );
      })}
    </ul>
  );
}

/** Visitors by browser and by operating system, one tab each. */
export function BrowsersCard({ browsers, os }: { browsers: readonly ValueShare[]; os: readonly ValueShare[] }) {
  return (
    <Panel
      title={t("browsers.title")}
      info={<MetricInfo ids={["breakdowns"]} label={t("browsers.title")} />}
      className="fit:min-h-0" contentClassName="fit:min-h-0 fit:flex-1">
      <Tabs defaultValue="browser" className="gap-4 fit:h-full">
        <TabsList variant="line" className="h-8 w-full justify-start gap-4 border-b border-border px-0">
          <TabsTrigger value="browser" className="flex-none px-0 font-normal data-active:text-violet-600 after:bg-violet-600!">
            {t("browsers.browser")}
          </TabsTrigger>
          <TabsTrigger value="os" className="flex-none px-0 font-normal data-active:text-violet-600 after:bg-violet-600!">
            {t("browsers.os")}
          </TabsTrigger>
        </TabsList>
        <TabsContent value="browser" className="fit:min-h-0">
          <ShareList items={browsers} dimension="browser" />
        </TabsContent>
        <TabsContent value="os" className="fit:min-h-0">
          <ShareList items={os} dimension="os" />
        </TabsContent>
      </Tabs>
    </Panel>
  );
}
