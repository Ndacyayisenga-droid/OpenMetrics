"use client";

import { ChartBar } from "lucide-react";
import { EmptyState } from "@/components/common/EmptyState";
import { Panel } from "@/components/common/Panel";
import { ShareBar } from "@/components/common/ShareBar";
import { Tabs, TabsContent, TabsList, TabsTrigger } from "@/components/ui/tabs";
// TODO(P1-33, #63): breakdowns from the stats API.
import { eventBreakdown, type Share } from "@/lib/app-data";
import { formatPercent, t, type MessageKey } from "@/lib/messages";

const tabs: { value: keyof typeof eventBreakdown; labelKey: MessageKey }[] = [
  { value: "events", labelKey: "eventsPage.tabTopEvents" },
  { value: "pages", labelKey: "eventsPage.tabTopPages" },
  { value: "sources", labelKey: "eventsPage.tabSources" },
];

function ShareList({ items }: { items: Share[] }) {
  if (items.length === 0) {
    return <EmptyState icon={ChartBar} title={t("empty.noData.title")} description={t("empty.noData.text")} />;
  }
  const max = Math.max(...items.map((i) => i.share));
  return (
    <ul className="flex flex-col gap-5 pt-2">
      {items.map((item) => (
        <li key={item.label} className="grid grid-cols-[1fr_auto] items-center gap-x-4 gap-y-2">
          <span className="text-sm">{item.label}</span>
          <span className="row-span-2 text-sm text-foreground/80 tabular-nums">{formatPercent(item.share)}</span>
          <ShareBar value={item.share} max={max} label={item.label} indicatorClassName="bg-violet-500/80" />
        </li>
      ))}
    </ul>
  );
}

export function EventBreakdown({ data = eventBreakdown }: { data?: typeof eventBreakdown }) {
  return (
    <Panel title={t("eventsPage.breakdown")}>
      <Tabs defaultValue="events" className="gap-4">
        <TabsList variant="line" className="h-9 w-full justify-start gap-4 border-b border-border px-0">
          {tabs.map((tab) => (
            <TabsTrigger
              key={tab.value}
              value={tab.value}
              className="flex-none px-0 font-normal data-active:text-violet-600 after:bg-violet-600!"
            >
              {t(tab.labelKey)}
            </TabsTrigger>
          ))}
        </TabsList>
        {tabs.map((tab) => (
          <TabsContent key={tab.value} value={tab.value}>
            <ShareList items={data[tab.value]} />
          </TabsContent>
        ))}
      </Tabs>
    </Panel>
  );
}
