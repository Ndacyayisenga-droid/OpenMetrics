import type { Metadata } from "next";
import { Suspense } from "react";
import { ShieldCheck } from "lucide-react";
import { EmptyState } from "@/components/common/EmptyState";
import { PageHeader, PageShell } from "@/components/common/PageHeader";
import { PageSkeleton } from "@/components/common/PageSkeleton";
import { QualityView } from "@/components/quality/QualityView";
import { TrafficSpikeFlags } from "@/components/quality/TrafficSpikeFlags";
import { getDataQuality } from "@/lib/data/quality";
import { getTrafficSpikes } from "@/lib/data/traffic-spikes";
import { getCurrentSite } from "@/lib/data/sites";
import { initLocale } from "@/lib/i18n/request-locale";
import { t } from "@/lib/messages";
import { DEFAULT_ENVIRONMENT, loadEnvironmentParam, loadQualityParams, loadSiteParam } from "@/lib/search-params";

export async function generateMetadata(): Promise<Metadata> {
  await initLocale();
  return { title: t("quality.title") };
}

export default async function QualityPage({ searchParams }: PageProps<"/[lang]/quality">) {
  await initLocale();
  const [{ site }, { environment }, { days }] = await Promise.all([
    loadSiteParam(searchParams),
    loadEnvironmentParam(searchParams),
    loadQualityParams(searchParams),
  ]);
  return (
    <Suspense fallback={<PageSkeleton />}>
      <Quality selected={site} environment={environment} days={Number(days)} />
    </Suspense>
  );
}

async function Quality({ selected, environment: requested, days }: { selected: string | null; environment: string | null; days: number }) {
  const site = await getCurrentSite(selected);
  // A stale `?environment=` (another site, a link) shows production, like the stats pages.
  const environment = requested && requested !== DEFAULT_ENVIRONMENT && site?.environments.includes(requested) ? requested : null;
  const [quality, spikes] = site
    ? await Promise.all([getDataQuality(site.id, environment, days), getTrafficSpikes(site.id, environment)])
    : [null, []];
  return (
    <PageShell>
      <PageHeader title={t("quality.title")} subtitle={t("quality.subtitle")} />
      {site && quality ? (
        <div className="flex flex-col gap-5">
          <TrafficSpikeFlags siteId={site.id} environment={environment} spikes={spikes} showEmpty />
          <QualityView siteId={site.id} environment={environment} days={days} quality={quality} />
        </div>
      ) : (
        <EmptyState icon={ShieldCheck} title={t("quality.title")} description={t("quality.noSite")} className="min-h-64" />
      )}
    </PageShell>
  );
}
