import type { Metadata } from "next";
import { Suspense } from "react";
import { FlaskConical } from "lucide-react";
import { EmptyState } from "@/components/common/EmptyState";
import { PageHeader, PageShell } from "@/components/common/PageHeader";
import { PageSkeleton } from "@/components/common/PageSkeleton";
import { PlaygroundView } from "@/components/playground/PlaygroundView";
import { getCurrentSite, getSiteSettings } from "@/lib/data/sites";
import { initLocale } from "@/lib/i18n/request-locale";
import { t } from "@/lib/messages";
import { DEFAULT_ENVIRONMENT, loadEnvironmentParam, loadSiteParam } from "@/lib/search-params";
import { publicApiUrl } from "@/lib/tracking-snippet";

export async function generateMetadata(): Promise<Metadata> {
  await initLocale();
  return { title: t("playground.title") };
}

export default async function PlaygroundPage({ searchParams }: PageProps<"/[lang]/playground">) {
  await initLocale();
  const [{ site }, { environment }] = await Promise.all([loadSiteParam(searchParams), loadEnvironmentParam(searchParams)]);
  return (
    <Suspense fallback={<PageSkeleton />}>
      <Playground selected={site} environment={environment} />
    </Suspense>
  );
}

async function Playground({ selected, environment: requested }: { selected: string | null; environment: string | null }) {
  const site = await getCurrentSite(selected);
  // A stale `?environment=` (another site, a link) sends to production, like the stats pages show it.
  const environment = requested && requested !== DEFAULT_ENVIRONMENT && site?.environments.includes(requested) ? requested : null;
  const settings = site ? await getSiteSettings(site.id) : undefined;
  const trackingKey = settings?.trackingKeys.find((key) => key.environment === (environment ?? DEFAULT_ENVIRONMENT))?.key;
  return (
    <PageShell>
      <PageHeader title={t("playground.title")} subtitle={t("playground.subtitle")} />
      {site && trackingKey ? (
        // Another site or environment starts over with its own templates and no response.
        <PlaygroundView
          key={`${site.id}/${environment ?? ""}`}
          siteId={site.id}
          environment={environment}
          hostname={site.hostnames[0]}
          trackingKey={trackingKey}
          apiUrl={publicApiUrl()}
        />
      ) : (
        <EmptyState icon={FlaskConical} title={t("playground.title")} description={t("playground.noSite")} className="min-h-64" />
      )}
    </PageShell>
  );
}
