"use client";

import { Megaphone } from "lucide-react";
import { DonutChart } from "@/components/common/DonutChart";
import { MetricInfo } from "@/components/common/MetricInfo";
import { Panel } from "@/components/common/Panel";
import { BreakdownList } from "@/components/reports/BreakdownList";
import { channelSlices } from "@/components/reports/channels";
import { Tabs, TabsContent, TabsList, TabsTrigger } from "@/components/ui/tabs";
import type { AcquisitionData, AcquisitionDimension } from "@/lib/data/types";
import { t, type MessageKey } from "@/lib/messages";

const breakdownTabs: { dimension: Exclude<AcquisitionDimension, "channel">; labelKey: MessageKey }[] = [
  { dimension: "source", labelKey: "acquisition.source" },
  { dimension: "medium", labelKey: "acquisition.medium" },
  { dimension: "campaign", labelKey: "acquisition.campaign" },
  { dimension: "term", labelKey: "acquisition.term" },
  { dimension: "content", labelKey: "acquisition.content" },
];

const tabClass = "flex-none px-0 font-normal data-active:text-violet-600 after:bg-violet-600!";

/** Reports → Acquisition: visitors by channel, and by source and UTM parameter. */
export function AcquisitionTab({ data }: { data: AcquisitionData }) {
  const { breakdowns } = data;
  return (
    <>
      <Panel
        title={t("acquisition.channels")}
        info={<MetricInfo ids={["channel"]} label={t("acquisition.channels")} />}
        contentClassName="flex flex-1 items-center"
      >
        <DonutChart slices={channelSlices(breakdowns.channel)} />
      </Panel>
      <Panel
        title={t("acquisition.sources")}
        info={<MetricInfo ids={["acquisition-breakdowns"]} label={t("acquisition.sources")} />}
      >
        <Tabs defaultValue="source" className="gap-4">
          <TabsList variant="line" className="h-8 w-full justify-start gap-4 overflow-x-auto border-b border-border px-0">
            {breakdownTabs.map(({ dimension, labelKey }) => (
              <TabsTrigger key={dimension} value={dimension} className={tabClass}>
                {t(labelKey)}
              </TabsTrigger>
            ))}
          </TabsList>
          {breakdownTabs.map(({ dimension }) => (
            <TabsContent key={dimension} value={dimension}>
              <BreakdownList icon={Megaphone} dimension={dimension} rows={breakdowns[dimension]} noneKey={dimension === "source" ? "acquisition.direct" : "acquisition.none"} />
            </TabsContent>
          ))}
        </Tabs>
      </Panel>
    </>
  );
}
