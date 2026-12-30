import type { Metadata } from "next";
import { Suspense } from "react";
import { MousePointerClick, Sparkles, Tags } from "lucide-react";
import { ChangeBadge, MetricCard } from "@/components/common/MetricCard";
import { MetricInfo } from "@/components/common/MetricInfo";
import { PageHeader, PageShell } from "@/components/common/PageHeader";
import { PageSkeleton } from "@/components/common/PageSkeleton";
import { InvalidRange, rangeCaption } from "@/components/common/StatsRange";
import { EventBreakdown } from "@/components/events/EventBreakdown";
import { EventsTrendCard } from "@/components/events/EventsTrendCard";
import { getAnnotations } from "@/lib/data/annotations";
import { getSegments } from "@/lib/data/segments";
import { getCurrentSite } from "@/lib/data/sites";
import { getEventsForRange } from "@/lib/data/stats";
import { initLocale } from "@/lib/i18n/request-locale";
import { formatNumber, formatPercent, t } from "@/lib/messages";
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

export async function generateMetadata(): Promise<Metadata> {
  await initLocale();
  return { title: t("eventsPage.title") };
}

// Phase 1 shows custom events by name; properties, the live feed and test events come with the Event Explorer (P3).

export default async function EventsPage({ searchParams }: PageProps<"/[lang]/events">) {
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
    <Suspense fallback={<PageSkeleton stats={3} />}>
      <Events selected={site} query={query} compare={toCompareQuery(compare)} />
    </Suspense>
  );
}

async function Events({
  selected,
  query: requested,
  compare,
}: {
  selected: string | null;
  query: RangeQuery;
  compare: CompareQuery;
}) {
  const site = await getCurrentSite(selected);
  const query = forSite(requested, site);
  const [data, segments, annotations] = await Promise.all([
    getEventsForRange(site, query, compare),
    getSegments(site?.id),
    getAnnotations(site?.id),
  ]);
  if (!data) return <InvalidRange path="/events" selected={selected} />;
  const top = data.names[0];

  return (
    <PageShell>
      <PageHeader
        title={t("eventsPage.title")}
        subtitle={data.range ? rangeCaption(data.range) : t("eventsPage.subtitle")}
      />
      <FilterBar siteId={site?.id} segments={segments} />

      <section className="grid gap-5 md:grid-cols-3">
        <MetricCard
          icon={MousePointerClick}
          iconClassName="bg-blue-100 text-blue-600"
          label={t("eventsPage.customEvents")}
          info={<MetricInfo ids={["custom-events"]} label={t("eventsPage.customEvents")} />}
          value={formatNumber(data.total)}
          footer={
            data.range &&
            data.change !== null && (
              <ChangeBadge
                value={data.change}
                title={t("stats.changeLabel", { change: `${data.change.toFixed(1)}%`, period: data.comparedWith ?? "" })}
              />
            )
          }
        />
        <MetricCard
          icon={Tags}
          iconClassName="bg-emerald-100 text-emerald-600"
          label={t("eventsPage.eventNames")}
          info={<MetricInfo ids={["custom-events-by-name"]} label={t("eventsPage.eventNames")} />}
          value={`${formatNumber(data.names.length)}${data.moreNames ? "+" : ""}`}
        />
        <MetricCard
          icon={Sparkles}
          iconClassName="bg-violet-100 text-violet-600"
          label={t("eventsPage.topEvent")}
          info={<MetricInfo ids={["custom-events-by-name"]} label={t("eventsPage.topEvent")} />}
          value={top ? top.name : "–"}
          footer={top && `(${formatPercent(top.share)})`}
        />
      </section>

      <section className="grid gap-5 xl:grid-cols-[1.45fr_1fr]">
        <EventsTrendCard data={data.trend} annotations={annotations} />
        <EventBreakdown names={data.names} more={data.moreNames} />
      </section>
    </PageShell>
  );
}
