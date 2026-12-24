import type { Metadata } from "next";
import { Suspense } from "react";
import { ExportMenu } from "@/components/common/ExportMenu";
import { PageHeader, PageShell } from "@/components/common/PageHeader";
import { PageSkeleton } from "@/components/common/PageSkeleton";
import { InvalidRange, rangeCaption } from "@/components/common/StatsRange";
import { ReportsView } from "@/components/reports/ReportsView";
// TODO(P2-19, #104): export the stats of the selected tab.
import { traffic } from "@/lib/dashboard-data";
import { getCurrentSite } from "@/lib/data/sites";
import { getAcquisitionForRange, getEngagementForRange, getLocationsForRange } from "@/lib/data/stats";
import { t } from "@/lib/messages";
import { loadRangeParams, loadSiteParam, toRangeQuery, type RangeQuery } from "@/lib/search-params";

export const metadata: Metadata = { title: t("reportsPage.title") };

export default async function ReportsPage({ searchParams }: PageProps<"/reports">) {
  const [{ site }, range] = await Promise.all([loadSiteParam(searchParams), loadRangeParams(searchParams)]);
  const query = toRangeQuery(range);
  return (
    <Suspense fallback={<PageSkeleton stats={4} />}>
      <Reports selected={site} query={query} />
    </Suspense>
  );
}

async function Reports({ selected, query }: { selected: string | null; query: RangeQuery }) {
  const site = await getCurrentSite(selected);
  const [acquisition, engagement, locations] = await Promise.all([
    getAcquisitionForRange(site, query),
    getEngagementForRange(site, query),
    getLocationsForRange(site, query),
  ]);
  if (!acquisition || !engagement || !locations) return <InvalidRange path="/reports" selected={selected} />;

  return (
    <PageShell>
      <PageHeader
        title={t("reportsPage.title")}
        subtitle={acquisition.range ? rangeCaption(acquisition.range) : t("reportsPage.subtitle")}
        actions={<ExportMenu rows={traffic.map((p) => ({ ...p }))} filename="open-metrics-traffic" />}
      />
      <ReportsView acquisition={acquisition} engagement={engagement} locations={locations} />
    </PageShell>
  );
}
