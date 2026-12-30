import type { Metadata } from "next";
import { Suspense } from "react";
import { PageShell } from "@/components/common/PageHeader";
import { PageSkeleton } from "@/components/common/PageSkeleton";
import { InvalidRange, rangeCaption } from "@/components/common/StatsRange";
import { FilterBar } from "@/components/filters/FilterBar";
import { GoalsView } from "@/components/goals/GoalsView";
import { getGoalsForRange } from "@/lib/data/goals";
import { getSegments } from "@/lib/data/segments";
import { getCurrentOrganization, getCurrentSite } from "@/lib/data/sites";
import { toFilterQuery } from "@/lib/filters";
import { initLocale } from "@/lib/i18n/request-locale";
import { t } from "@/lib/messages";
import { roleAccess } from "@/lib/roles";
import {
  forSite,
  loadCompareParams,
  loadEnvironmentParam,
  loadFilterParams,
  loadRangeParams,
  loadSiteParam,
  toCompareQuery,
  toEnvironmentQuery,
  toRangeQuery,
  type CompareQuery,
  type RangeQuery,
} from "@/lib/search-params";

export async function generateMetadata(): Promise<Metadata> {
  await initLocale();
  return { title: t("goalsPage.title") };
}

export default async function GoalsPage({ searchParams }: PageProps<"/[lang]/goals">) {
  await initLocale();
  const [{ site }, { environment }, range, { filter }, compare] = await Promise.all([
    loadSiteParam(searchParams),
    loadEnvironmentParam(searchParams),
    loadRangeParams(searchParams),
    loadFilterParams(searchParams),
    loadCompareParams(searchParams),
  ]);
  const query: RangeQuery = { ...toRangeQuery(range), ...toFilterQuery(filter), ...toEnvironmentQuery(environment) };
  return (
    <Suspense fallback={<PageSkeleton />}>
      <Goals selected={site} query={query} compare={toCompareQuery(compare)} />
    </Suspense>
  );
}

async function Goals({ selected, query: requested, compare }: { selected: string | null; query: RangeQuery; compare: CompareQuery }) {
  const [site, organization] = await Promise.all([getCurrentSite(selected), getCurrentOrganization()]);
  const query = forSite(requested, site);
  const [data, segments] = await Promise.all([getGoalsForRange(site, query, compare), getSegments(site?.id)]);
  if (!data) return <InvalidRange path="/goals" selected={selected} />;

  return (
    <PageShell>
      <GoalsView
        siteId={site?.id ?? null}
        canEdit={roleAccess(organization?.role).canEditAnalysis}
        goals={data.goals}
        comparedWith={data.comparedWith}
        currency={data.currency}
        subtitle={data.range ? rangeCaption(data.range) : t("goalsPage.subtitle")}
        filters={<FilterBar siteId={site?.id} segments={segments} />}
      />
    </PageShell>
  );
}
