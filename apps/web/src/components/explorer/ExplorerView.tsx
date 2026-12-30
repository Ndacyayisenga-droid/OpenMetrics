"use client";

import { ExplorerEvents } from "@/components/explorer/ExplorerEvents";
import { tabClass } from "@/components/explorer/EventDetails";
import { RejectedEvents } from "@/components/explorer/RejectedEvents";
import { Tabs, TabsContent, TabsList, TabsTrigger } from "@/components/ui/tabs";
import type { ExplorerEventPage, RejectedEventPage } from "@/lib/data/types";
import { NO_FILTERS, type ExplorerFilters } from "@/lib/explorer-filters";
import { t } from "@/lib/messages";

export interface ExplorerViewProps {
  siteId: string;
  /** The environment; production when null. */
  environment: string | null;
  /** The only event name listed and streamed, or all when null. */
  eventName: string | null;
  /** The other filters of the list and stream, and the list's window. */
  filters?: ExplorerFilters;
  /** The site's IANA timezone: times show on its clock, like every other report. */
  timezone: string;
  initial: ExplorerEventPage;
  rejected: RejectedEventPage;
}

/** The Event Explorer (docs/ARCHITECTURE.md, D1): stored and live events, and the events ingest rejected. */
export function ExplorerView({ siteId, environment, eventName, filters = NO_FILTERS, timezone, initial, rejected }: ExplorerViewProps) {
  return (
    <Tabs defaultValue="events" className="gap-5">
      <TabsList variant="line" className="h-9 w-full justify-start gap-5 border-b border-border px-0">
        <TabsTrigger value="events" className={tabClass}>{t("explorerPage.tabEvents")}</TabsTrigger>
        <TabsTrigger value="rejected" className={tabClass}>{t("explorerPage.tabRejected")}</TabsTrigger>
      </TabsList>
      {/* Both stay mounted, so the live stream keeps running while the Rejected tab is open. */}
      <TabsContent value="events" keepMounted>
        <ExplorerEvents siteId={siteId} environment={environment} eventName={eventName} filters={filters} timezone={timezone} initial={initial} />
      </TabsContent>
      <TabsContent value="rejected" keepMounted>
        <RejectedEvents siteId={siteId} environment={environment} timezone={timezone} initial={rejected} />
      </TabsContent>
    </Tabs>
  );
}
