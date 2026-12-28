import { Suspense } from "react";
import { redirect } from "next/navigation";
import { BrowsersCard } from "@/components/dashboard/BrowsersCard";
import { CountryCard } from "@/components/dashboard/CountryCard";
import { DevicesCard } from "@/components/dashboard/DevicesCard";
import { StatCard } from "@/components/dashboard/StatCard";
import { TopPagesCard } from "@/components/dashboard/TopPagesCard";
import { TrafficOverviewCard } from "@/components/dashboard/TrafficOverviewCard";
import { VisitorsNow } from "@/components/dashboard/VisitorsNow";
import { PageHeader } from "@/components/common/PageHeader";
import { PageSkeleton } from "@/components/common/PageSkeleton";
import { InvalidRange, rangeCaption } from "@/components/common/StatsRange";
import { getCurrentUser } from "@/lib/data/me";
import { getCurrentSite, getSites } from "@/lib/data/sites";
import { getAnnotations } from "@/lib/data/annotations";
import { getSegments } from "@/lib/data/segments";
import { getDashboardForRange, getVisitorsNow } from "@/lib/data/stats";
import { getTrafficSpikes } from "@/lib/data/traffic-spikes";
import { TrafficSpikeFlags } from "@/components/quality/TrafficSpikeFlags";
import { initLocale } from "@/lib/i18n/request-locale";
import { t } from "@/lib/messages";
import { FilterBar } from "@/components/filters/FilterBar";
import { toFilterQuery } from "@/lib/filters";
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

export default async function DashboardPage({ searchParams }: PageProps<"/[lang]">) {
  await initLocale();
  // The user's name loads alongside the sites, not after them (getCurrentUser is cached per request).
  const [{ site }, { environment }, range, { filter }, compare, sites] = await Promise.all([
    loadSiteParam(searchParams),
    loadEnvironmentParam(searchParams),
    loadRangeParams(searchParams),
    loadFilterParams(searchParams),
    loadCompareParams(searchParams),
    getSites(),
    getCurrentUser(),
  ]);
  // A new organization starts with onboarding: add a website, install the script, see the first event.
  if (sites.length === 0) redirect("/onboarding");
  const query: RangeQuery = { ...toRangeQuery(range), ...toFilterQuery(filter), ...toEnvironmentQuery(environment) };
  // Another site or range reloads the data in a transition (PageTransition.tsx): the current numbers stay, dimmed,
  // until the new ones are ready. The skeleton shows only when the dashboard has nothing to show yet.
  return (
    <Suspense fallback={<PageSkeleton layout="dashboard" stats={6} />}>
      <Dashboard selected={site} query={query} compare={toCompareQuery(compare)} />
    </Suspense>
  );
}

async function Dashboard({
  selected,
  query: requested,
  compare,
}: {
  selected: string | null;
  query: RangeQuery;
  compare: CompareQuery;
}) {
  const [user, site] = await Promise.all([getCurrentUser(), getCurrentSite(selected)]);
  const query = forSite(requested, site);
  const [data, visitorsNow, segments, annotations, spikes] = await Promise.all([
    getDashboardForRange(site, query, compare),
    site ? getVisitorsNow(site.id, query.environment) : null,
    getSegments(site?.id),
    getAnnotations(site?.id),
    site ? getTrafficSpikes(site.id, query.environment ?? null) : [],
  ]);
  if (!data) return <InvalidRange path="/" selected={selected} />;

  return (
    <div className="flex w-full flex-col gap-6 px-6 pt-8 pb-12 lg:px-10 fit:grid fit:h-full fit:grid-rows-[auto_auto_minmax(15rem,1.35fr)_minmax(12rem,1fr)] fit:gap-5 fit:pt-7 fit:pb-7 compact:gap-4 compact:pt-5 compact:pb-5">
      {/* One row of the fit layout: the header and the filters under it. */}
      <div className="flex flex-col gap-4 compact:gap-3">
        <PageHeader
          title={t("dashboard.welcome", { name: user.name })}
          subtitle={data.range ? rangeCaption(data.range) : t("dashboard.subtitle")}
          actions={
            site && <VisitorsNow
                key={`${site.id}:${query.environment ?? ""}`}
                siteId={site.id}
                environment={query.environment}
                initial={visitorsNow}
              />
          }
        />
        <FilterBar siteId={site?.id} segments={segments} />
        {site && <TrafficSpikeFlags siteId={site.id} environment={query.environment ?? null} spikes={spikes} />}
      </div>

      <section className="grid gap-5 sm:grid-cols-2 lg:grid-cols-3 2xl:grid-cols-6 compact:gap-4">
        {data.stats.map((metric) => (
          <StatCard key={metric.id} metric={metric} />
        ))}
      </section>

      <section className="grid gap-5 xl:grid-cols-[1.3fr_1fr] fit:min-h-0 compact:gap-4">
        <TrafficOverviewCard data={data.traffic} siteId={site?.id} annotations={annotations} />
        <CountryCard items={data.countries} />
      </section>

      <section className="grid gap-5 md:grid-cols-2 xl:grid-cols-[1fr_1.05fr_1fr] fit:min-h-0 compact:gap-4">
        <TopPagesCard pages={data.topPages} />
        <DevicesCard items={data.devices} />
        <BrowsersCard browsers={data.browsers} os={data.operatingSystems} />
      </section>
    </div>
  );
}
