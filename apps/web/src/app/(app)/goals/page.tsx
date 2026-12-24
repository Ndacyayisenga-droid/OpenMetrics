import type { Metadata } from "next";
import { Suspense } from "react";
import { PageShell } from "@/components/common/PageHeader";
import { PageSkeleton } from "@/components/common/PageSkeleton";
import { InvalidRange, rangeCaption } from "@/components/common/StatsRange";
import { FilterBar } from "@/components/filters/FilterBar";
import { GoalsView } from "@/components/goals/GoalsView";
import { getGoalsForRange } from "@/lib/data/goals";
import { getSegments } from "@/lib/data/segments";
import { getCurrentSite } from "@/lib/data/sites";
import { toFilterQuery } from "@/lib/filters";
import { t } from "@/lib/messages";
import { loadFilterParams, loadRangeParams, loadSiteParam, toRangeQuery, type RangeQuery } from "@/lib/search-params";

export const metadata: Metadata = { title: t("goalsPage.title") };

export default async function GoalsPage({ searchParams }: PageProps<"/goals">) {
  const [{ site }, range, { filter }] = await Promise.all([
    loadSiteParam(searchParams),
    loadRangeParams(searchParams),
    loadFilterParams(searchParams),
  ]);
  const query: RangeQuery = { ...toRangeQuery(range), ...toFilterQuery(filter) };
  return (
    <Suspense fallback={<PageSkeleton />}>
      <Goals selected={site} query={query} />
    </Suspense>
  );
}

async function Goals({ selected, query }: { selected: string | null; query: RangeQuery }) {
  const site = await getCurrentSite(selected);
  const [data, segments] = await Promise.all([getGoalsForRange(site, query), getSegments(site?.id)]);
  if (!data) return <InvalidRange path="/goals" selected={selected} />;

  return (
    <PageShell>
      <GoalsView
        siteId={site?.id ?? null}
        goals={data.goals}
        subtitle={data.range ? rangeCaption(data.range) : t("goalsPage.subtitle")}
        filters={<FilterBar siteId={site?.id} segments={segments} />}
      />
    </PageShell>
  );
}
