"use client";

import { Globe } from "lucide-react";
import { MetricInfo } from "@/components/common/MetricInfo";
import { Panel } from "@/components/common/Panel";
import { BreakdownList } from "@/components/reports/BreakdownList";
import { Tabs, TabsContent, TabsList, TabsTrigger } from "@/components/ui/tabs";
import type { LocationData, LocationDimension } from "@/lib/data/types";
import { t, type MessageKey } from "@/lib/messages";

const locationTabs: { dimension: LocationDimension; labelKey: MessageKey }[] = [
  { dimension: "country", labelKey: "locations.country" },
  { dimension: "region", labelKey: "locations.region" },
  { dimension: "city", labelKey: "locations.city" },
];

const tabClass = "flex-none px-0 font-normal data-active:text-violet-600 after:bg-violet-600!";

/** Reports → Locations: visitors by country, region and city, with how precise these are. */
export function LocationsTab({ data }: { data: LocationData }) {
  const { breakdowns, notCollected } = data;
  // The dimensions the site does not store any more are left out; their old rows would look like current data.
  const tabs = locationTabs.filter(({ dimension }) => !notCollected.includes(dimension));
  return (
    <Panel
      title={t("locations.title")}
      info={<MetricInfo ids={["locations"]} label={t("locations.title")} />}
      action={<Attribution />}
    >
      <Tabs defaultValue="country" className="gap-4">
        <TabsList variant="line" className="h-8 w-full justify-start gap-4 overflow-x-auto border-b border-border px-0">
          {tabs.map(({ dimension, labelKey }) => (
            <TabsTrigger key={dimension} value={dimension} className={tabClass}>
              {t(labelKey)}
            </TabsTrigger>
          ))}
        </TabsList>
        {tabs.map(({ dimension }) => (
          <TabsContent key={dimension} value={dimension}>
            <BreakdownList
              icon={Globe}
              dimension={dimension}
              rows={breakdowns[dimension]}
              noneKey="locations.unknown"
              emptyText={dimension === "country" ? undefined : t("locations.noRegions")}
            />
          </TabsContent>
        ))}
      </Tabs>
      {notCollected.length > 0 && (
        <p className="mt-4 text-xs text-muted-foreground">
          {t(notCollected.includes("region") ? "locations.countryOnly" : "locations.noCities")}
        </p>
      )}
      <p className="mt-4 text-xs text-muted-foreground">{t("locations.precision")}</p>
    </Panel>
  );
}

/** DB-IP's data is licensed under CC BY 4.0, which requires this link wherever it is shown (see CountryCard). */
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
