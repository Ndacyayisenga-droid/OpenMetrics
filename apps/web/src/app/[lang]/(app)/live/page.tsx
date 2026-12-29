import type { Metadata } from "next";
import { Suspense } from "react";
import { Activity } from "lucide-react";
import { EmptyState } from "@/components/common/EmptyState";
import { PageHeader, PageShell } from "@/components/common/PageHeader";
import { PageSkeleton } from "@/components/common/PageSkeleton";
import { LiveView } from "@/components/live/LiveView";
import { getLiveData } from "@/lib/data/live";
import { getCurrentSite } from "@/lib/data/sites";
import { initLocale } from "@/lib/i18n/request-locale";
import { t } from "@/lib/messages";
import { forSite, loadEnvironmentParam, loadSiteParam, toEnvironmentQuery } from "@/lib/search-params";

export async function generateMetadata(): Promise<Metadata> {
  await initLocale();
  return { title: t("livePage.title") };
}

export default async function LivePage({ searchParams }: PageProps<"/[lang]/live">) {
  await initLocale();
  const [{ site }, { environment }] = await Promise.all([loadSiteParam(searchParams), loadEnvironmentParam(searchParams)]);
  return (
    <Suspense fallback={<PageSkeleton />}>
      <Live selected={site} environment={environment} />
    </Suspense>
  );
}

async function Live({ selected, environment }: { selected: string | null; environment: string | null }) {
  const site = await getCurrentSite(selected);
  // An environment the site does not have shows production, as on the other pages.
  const query = forSite(toEnvironmentQuery(environment), site);
  const initial = site ? await getLiveData(site.id, query.environment) : null;
  return (
    <PageShell>
      <PageHeader title={t("livePage.title")} subtitle={t("livePage.subtitle")} />
      {site ? (
        // A new site or environment restarts the refreshes with its own first reading.
        <LiveView key={`${site.id}:${query.environment ?? ""}`} siteId={site.id} environment={query.environment}
          timezone={site.timezone} initial={initial} />
      ) : (
        <EmptyState icon={Activity} title={t("livePage.title")} description={t("livePage.noSite")} className="min-h-64" />
      )}
    </PageShell>
  );
}
