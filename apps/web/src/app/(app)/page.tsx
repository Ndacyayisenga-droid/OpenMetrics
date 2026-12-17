import { Suspense } from "react";
import Link from "next/link";
import { CalendarX } from "lucide-react";
import { CountryCard } from "@/components/dashboard/CountryCard";
import { DevicesCard } from "@/components/dashboard/DevicesCard";
import { RecentEventsCard } from "@/components/dashboard/RecentEventsCard";
import { StatCard } from "@/components/dashboard/StatCard";
import { StatusIndicator } from "@/components/dashboard/StatusIndicator";
import { TopPagesCard } from "@/components/dashboard/TopPagesCard";
import { TrafficOverviewCard } from "@/components/dashboard/TrafficOverviewCard";
import { PageHeader, PageShell } from "@/components/common/PageHeader";
import { PageSkeleton } from "@/components/common/PageSkeleton";
import { buttonVariants } from "@/components/ui/button";
import { Card } from "@/components/ui/card";
import { getCurrentUser } from "@/lib/data/me";
import { recentEvents } from "@/lib/data/mock-only";
import { getCurrentSite } from "@/lib/data/sites";
import { getDashboardForRange } from "@/lib/data/stats";
import type { DashboardRange } from "@/lib/data/types";
import { formatLongDate, formatShortDate, t } from "@/lib/messages";
import { cn } from "@/lib/utils";
import { loadRangeParams, loadSiteParam, toRangeQuery, withSite, type RangeQuery } from "@/lib/search-params";

export default async function DashboardPage({ searchParams }: PageProps<"/">) {
  const [{ site }, range] = await Promise.all([loadSiteParam(searchParams), loadRangeParams(searchParams)]);
  const query = toRangeQuery(range);
  // A new key for another site or range shows the skeleton while that data loads, instead of the old numbers.
  return (
    <Suspense key={JSON.stringify([site, query])} fallback={<PageSkeleton layout="dashboard" stats={4} />}>
      <Dashboard selected={site} query={query} />
    </Suspense>
  );
}

/** "Dec 2 – Dec 31, 2026 · times in Europe/Berlin", with one date for a range of one day. */
function rangeCaption({ from, to, timezone }: DashboardRange): string {
  const dates = from === to ? formatLongDate(from) : `${formatShortDate(from)} – ${formatLongDate(to)}`;
  return t("dashboard.range", { dates, timezone });
}

/** Shown instead of the dashboard for a range the stats API refuses, with a way back to the default range. */
function InvalidRange({ selected }: { selected: string | null }) {
  return (
    <PageShell>
      <Card role="alert" className="items-center gap-3 px-6 py-16 text-center">
        <span className="grid size-11 place-items-center rounded-full bg-muted text-muted-foreground">
          <CalendarX className="size-5" strokeWidth={1.75} aria-hidden />
        </span>
        <h1 className="text-lg font-medium">{t("dashboard.invalidRange.title")}</h1>
        <p className="max-w-md text-sm text-muted-foreground">{t("dashboard.invalidRange.text")}</p>
        <Link href={withSite("/", selected)} className={cn(buttonVariants(), "mt-2 h-9 bg-violet-600 px-3 font-normal text-white hover:bg-violet-700")}>
          {t("dashboard.invalidRange.action")}
        </Link>
      </Card>
    </PageShell>
  );
}

async function Dashboard({ selected, query }: { selected: string | null; query: RangeQuery }) {
  const [user, site] = await Promise.all([getCurrentUser(), getCurrentSite(selected)]);
  const data = await getDashboardForRange(site?.id, query);
  if (!data) return <InvalidRange selected={selected} />;

  return (
    <div className="flex w-full flex-col gap-6 px-6 pt-8 pb-12 lg:px-10 fit:grid fit:h-full fit:grid-rows-[auto_auto_minmax(15rem,1.35fr)_minmax(12rem,1fr)] fit:gap-5 fit:pt-7 fit:pb-7 compact:gap-4 compact:pt-5 compact:pb-5">
      <PageHeader
        title={t("dashboard.welcome", { name: user.name })}
        subtitle={data.range ? rangeCaption(data.range) : t("dashboard.subtitle")}
        actions={<StatusIndicator />}
      />

      <section className="grid gap-5 sm:grid-cols-2 xl:grid-cols-4 compact:gap-4">
        {data.stats.map((metric) => (
          <StatCard key={metric.id} metric={metric} />
        ))}
      </section>

      <section className="grid gap-5 xl:grid-cols-[1.3fr_1fr] fit:min-h-0 compact:gap-4">
        <TrafficOverviewCard data={data.traffic} />
        <CountryCard items={data.countries} />
      </section>

      <section className="grid gap-5 md:grid-cols-2 xl:grid-cols-[1fr_1.05fr_1fr] fit:min-h-0 compact:gap-4">
        <TopPagesCard pages={data.topPages} />
        <DevicesCard items={data.devices} />
        <RecentEventsCard events={recentEvents} sample />
      </section>
    </div>
  );
}
