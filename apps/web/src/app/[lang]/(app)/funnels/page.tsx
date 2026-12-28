import type { Metadata } from "next";
import { Suspense } from "react";
import { PageShell } from "@/components/common/PageHeader";
import { PageSkeleton } from "@/components/common/PageSkeleton";
import { InvalidRange, rangeCaption } from "@/components/common/StatsRange";
import { FilterBar } from "@/components/filters/FilterBar";
import { FunnelsView } from "@/components/funnels/FunnelsView";
import { getFunnelsForRange } from "@/lib/data/funnels";
import { getSegments } from "@/lib/data/segments";
import { getCurrentOrganization, getCurrentSite } from "@/lib/data/sites";
import { toFilterQuery } from "@/lib/filters";
import { initLocale } from "@/lib/i18n/request-locale";
import { t } from "@/lib/messages";
import { roleAccess } from "@/lib/roles";
import {
  forSite,
  loadEnvironmentParam,
  loadFilterParams,
  loadFunnelParam,
  loadRangeParams,
  loadSiteParam,
  toEnvironmentQuery,
  toRangeQuery,
  type RangeQuery,
} from "@/lib/search-params";

export async function generateMetadata(): Promise<Metadata> {
  await initLocale();
  return { title: t("funnelsPage.title") };
}

export default async function FunnelsPage({ searchParams }: PageProps<"/[lang]/funnels">) {
  await initLocale();
  const [{ site }, { environment }, range, { filter }, { funnel }] = await Promise.all([
    loadSiteParam(searchParams),
    loadEnvironmentParam(searchParams),
    loadRangeParams(searchParams),
    loadFilterParams(searchParams),
    loadFunnelParam(searchParams),
  ]);
  const query: RangeQuery = { ...toRangeQuery(range), ...toFilterQuery(filter), ...toEnvironmentQuery(environment) };
  return (
    <Suspense fallback={<PageSkeleton />}>
      <Funnels selected={site} query={query} funnel={funnel} />
    </Suspense>
  );
}

async function Funnels({
  selected,
  query: requested,
  funnel,
}: {
  selected: string | null;
  query: RangeQuery;
  funnel: string | null;
}) {
  const [site, organization] = await Promise.all([getCurrentSite(selected), getCurrentOrganization()]);
  const query = forSite(requested, site);
  const [data, segments] = await Promise.all([getFunnelsForRange(site, query, funnel), getSegments(site?.id)]);
  if (!data) return <InvalidRange path="/funnels" selected={selected} />;

  return (
    <PageShell>
      <FunnelsView
        siteId={site?.id ?? null}
        canEdit={roleAccess(organization?.role).canEditAnalysis}
        data={data}
        subtitle={data.range ? rangeCaption(data.range) : t("funnelsPage.subtitle")}
        filters={<FilterBar siteId={site?.id} segments={segments} />}
      />
    </PageShell>
  );
}
