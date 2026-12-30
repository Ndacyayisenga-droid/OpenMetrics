import type { Metadata } from "next";
import { Suspense } from "react";
import { Activity } from "lucide-react";
import { EmptyState } from "@/components/common/EmptyState";
import { PageHeader, PageShell } from "@/components/common/PageHeader";
import { PageSkeleton } from "@/components/common/PageSkeleton";
import { ExplorerView } from "@/components/explorer/ExplorerView";
import { SendTestEvent } from "@/components/explorer/SendTestEvent";
import { getExplorerEvents, getRejectedEvents } from "@/lib/data/explorer";
import { getCurrentSite } from "@/lib/data/sites";
import { toExplorerFilters, type ExplorerFilters } from "@/lib/explorer-filters";
import { initLocale } from "@/lib/i18n/request-locale";
import { t } from "@/lib/messages";
import { DEFAULT_ENVIRONMENT, loadEnvironmentParam, loadExplorerParams, loadSiteParam } from "@/lib/search-params";

export async function generateMetadata(): Promise<Metadata> {
  await initLocale();
  return { title: t("explorerPage.title") };
}

export default async function ExplorerPage({ searchParams }: PageProps<"/[lang]/explorer">) {
  await initLocale();
  const [{ site }, { environment }, { event, ...filters }] = await Promise.all([
    loadSiteParam(searchParams),
    loadEnvironmentParam(searchParams),
    loadExplorerParams(searchParams),
  ]);
  return (
    <Suspense fallback={<PageSkeleton />}>
      <Explorer selected={site} environment={environment} eventName={event} filters={toExplorerFilters(filters)} />
    </Suspense>
  );
}

const EVENT_NAME = /^[A-Za-z0-9_.:-]{1,120}$/;

async function Explorer({
  selected,
  environment: requested,
  eventName: requestedName,
  filters,
}: {
  selected: string | null;
  environment: string | null;
  eventName: string | null;
  filters: ExplorerFilters;
}) {
  const site = await getCurrentSite(selected);
  // A stale `?environment=` (another site, a link) shows production, like the stats pages; an invalid `?event=` all names.
  const environment = requested && requested !== DEFAULT_ENVIRONMENT && site?.environments.includes(requested) ? requested : null;
  const eventName = requestedName && EVENT_NAME.test(requestedName) ? requestedName : null;
  const [initial, rejected] = site
    ? await Promise.all([
        getExplorerEvents(site.id, { environment, eventName, filters, cursor: null }),
        getRejectedEvents(site.id, { environment, outcome: null, cursor: null }),
      ])
    : [null, null];
  return (
    <PageShell>
      <PageHeader
        title={t("explorerPage.title")}
        subtitle={t("explorerPage.subtitle")}
        actions={site && <SendTestEvent key={`${site.id}/${environment ?? ""}`} siteId={site.id} environment={environment} />}
      />
      {site && initial && rejected ? (
        // Another site, environment, name or filter starts over with its own first page and stream.
        <ExplorerView
          key={`${site.id}/${environment ?? ""}/${eventName ?? ""}/${JSON.stringify(filters)}`}
          siteId={site.id}
          environment={environment}
          eventName={eventName}
          filters={filters}
          timezone={site.timezone}
          initial={initial}
          rejected={rejected}
        />
      ) : (
        <EmptyState icon={Activity} title={t("explorerPage.title")} description={t("explorerPage.noSite")} className="min-h-64" />
      )}
    </PageShell>
  );
}
