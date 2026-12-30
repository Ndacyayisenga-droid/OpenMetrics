import type { Metadata } from "next";
import { Suspense } from "react";
import { Activity } from "lucide-react";
import { EmptyState } from "@/components/common/EmptyState";
import { PageHeader, PageShell } from "@/components/common/PageHeader";
import { PageSkeleton } from "@/components/common/PageSkeleton";
import { LiveView } from "@/components/live/LiveView";
import { FilterBar } from "@/components/filters/FilterBar";
import { getLiveData } from "@/lib/data/live";
import { getSegments } from "@/lib/data/segments";
import { getCurrentSite } from "@/lib/data/sites";
import { initLocale } from "@/lib/i18n/request-locale";
import { toFilterQuery } from "@/lib/filters";
import { t } from "@/lib/messages";
import { forSite, loadEnvironmentParam, loadFilterParams, loadSiteParam, toEnvironmentQuery } from "@/lib/search-params";

export async function generateMetadata(): Promise<Metadata> {
  await initLocale();
  return { title: t("livePage.title") };
}

export default async function LivePage({ searchParams }: PageProps<"/[lang]/live">) {
  await initLocale();
  const [{ site }, { environment }, { filter }] = await Promise.all([
    loadSiteParam(searchParams),
    loadEnvironmentParam(searchParams),
    loadFilterParams(searchParams),
  ]);
  return (
    <Suspense fallback={<PageSkeleton />}>
      <Live selected={site} environment={environment} filter={toFilterQuery(filter).filter ?? []} />
    </Suspense>
  );
}

async function Live({ selected, environment, filter }: { selected: string | null; environment: string | null; filter: string[] }) {
  const site = await getCurrentSite(selected);
  // An environment the site does not have shows production, as on the other pages.
  const query = forSite(toEnvironmentQuery(environment), site);
  const [initial, segments] = await Promise.all([
    site ? getLiveData(site.id, query.environment, filter) : null,
    getSegments(site?.id),
  ]);
  return (
    <PageShell>
      <PageHeader title={t("livePage.title")} subtitle={t("livePage.subtitle")} />
      <FilterBar siteId={site?.id} segments={segments} />
      {site ? (
        // A new site, environment or filter restarts the refreshes with its own first reading.
        <LiveView key={`${site.id}:${query.environment ?? ""}:${filter.join("&")}`} siteId={site.id}
          environment={query.environment} filter={filter} timezone={site.timezone} initial={initial} />
      ) : (
        <EmptyState icon={Activity} title={t("livePage.title")} description={t("livePage.noSite")} className="min-h-64" />
      )}
    </PageShell>
  );
}
