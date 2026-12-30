import type { Metadata } from "next";
import { Suspense } from "react";
import { ExportMenu } from "@/components/common/ExportMenu";
import { PageHeader, PageShell } from "@/components/common/PageHeader";
import { PageSkeleton } from "@/components/common/PageSkeleton";
import { InvalidRange, rangeCaption } from "@/components/common/StatsRange";
import { ReportsView } from "@/components/reports/ReportsView";
import { reportsTab } from "@/components/reports/tabs";
import { getAnnotations } from "@/lib/data/annotations";
import { getGoalsForRange } from "@/lib/data/goals";
import { getReports, getReportSchedules } from "@/lib/data/reports";
import { getRevenueForRange } from "@/lib/data/revenue";
import { getSegments } from "@/lib/data/segments";
import { getCurrentOrganization, getCurrentSite } from "@/lib/data/sites";
import { getAcquisitionForRange, getEngagementForRange, getLocationsForRange, getOverviewForRange } from "@/lib/data/stats";
import { initLocale } from "@/lib/i18n/request-locale";
import { t } from "@/lib/messages";
import { roleAccess } from "@/lib/roles";
import { FilterBar } from "@/components/filters/FilterBar";
import { toFilterQuery } from "@/lib/filters";
import {
  forSite,
  loadAcquisitionCountParam,
  loadCompareParams,
  loadEnvironmentParam,
  loadFilterParams,
  loadRangeParams,
  loadSiteParam,
  toCompareQuery,
  toEnvironmentQuery,
  toRangeQuery,
  type AcquisitionCount,
  type CompareQuery,
  type RangeQuery,
} from "@/lib/search-params";

export async function generateMetadata(): Promise<Metadata> {
  await initLocale();
  return { title: t("reportsPage.title") };
}

export default async function ReportsPage({ searchParams }: PageProps<"/[lang]/reports">) {
  await initLocale();
  const { tab, report } = await searchParams;
  const [{ site }, { environment }, range, { filter }, compare, { count }] = await Promise.all([
    loadSiteParam(searchParams),
    loadEnvironmentParam(searchParams),
    loadRangeParams(searchParams),
    loadFilterParams(searchParams),
    loadCompareParams(searchParams),
    loadAcquisitionCountParam(searchParams),
  ]);
  const query: RangeQuery = { ...toRangeQuery(range), ...toFilterQuery(filter), ...toEnvironmentQuery(environment) };
  return (
    <Suspense fallback={<PageSkeleton stats={4} />}>
      <Reports
        selected={site}
        query={query}
        compare={toCompareQuery(compare)}
        count={count}
        tab={tab}
        reportId={typeof report === "string" ? report : undefined}
      />
    </Suspense>
  );
}

async function Reports({
  selected,
  query: requested,
  compare,
  count,
  tab,
  reportId,
}: {
  selected: string | null;
  query: RangeQuery;
  compare: CompareQuery;
  /** What Reports → Acquisition counts (`?count=`). */
  count: AcquisitionCount;
  tab: string | string[] | undefined;
  reportId: string | undefined;
}) {
  const [site, organization] = await Promise.all([getCurrentSite(selected), getCurrentOrganization()]);
  // Owners, admins and editors schedule email reports (the API's `listReportSchedules`).
  const canSchedule = site !== undefined && roleAccess(organization?.role).canEditAnalysis;
  const query = forSite(requested, site);
  const [overview, acquisition, engagement, locations, conversions, revenue, segments, annotations, reports, schedules] = await Promise.all([
    getOverviewForRange(site, query, compare),
    getAcquisitionForRange(site, query, count),
    getEngagementForRange(site, query, compare),
    getLocationsForRange(site, query),
    getGoalsForRange(site, query, compare),
    getRevenueForRange(site, query, compare),
    getSegments(site?.id),
    getAnnotations(site?.id),
    getReports(site?.id),
    canSchedule ? getReportSchedules(site.id) : undefined,
  ]);
  if (!overview || !acquisition || !engagement || !locations || !conversions || !revenue) return <InvalidRange path="/reports" selected={selected} />;

  return (
    <PageShell>
      <PageHeader
        title={t("reportsPage.title")}
        subtitle={acquisition.range ? rangeCaption(acquisition.range) : t("reportsPage.subtitle")}
        actions={<ExportMenu rows={overview.traffic.map(({ date, visitors, pageviews }) => ({ date, visitors, pageviews }))} filename="open-metrics-traffic" />}
      />
      <FilterBar siteId={site?.id} segments={segments} />
      <ReportsView
        siteId={site?.id}
        overview={overview}
        annotations={annotations}
        acquisition={acquisition}
        engagement={engagement}
        locations={locations}
        conversions={conversions}
        revenue={revenue}
        reports={reports}
        schedules={schedules}
        tab={reportsTab(tab, schedules !== undefined)}
        reportId={reportId}
      />
    </PageShell>
  );
}
