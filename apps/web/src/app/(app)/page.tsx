import { CountryCard } from "@/components/dashboard/CountryCard";
import { DevicesCard } from "@/components/dashboard/DevicesCard";
import { RecentEventsCard } from "@/components/dashboard/RecentEventsCard";
import { StatCard } from "@/components/dashboard/StatCard";
import { StatusIndicator } from "@/components/dashboard/StatusIndicator";
import { TopPagesCard } from "@/components/dashboard/TopPagesCard";
import { TrafficOverviewCard } from "@/components/dashboard/TrafficOverviewCard";
import { PageHeader } from "@/components/common/PageHeader";
import { getCurrentUser } from "@/lib/data/me";
import { recentEvents } from "@/lib/data/mock-only";
import { getCurrentSite } from "@/lib/data/sites";
import { emptyDashboard, getDashboardData } from "@/lib/data/stats";
import { t } from "@/lib/messages";
import { loadSiteParam } from "@/lib/search-params";

export default async function DashboardPage({ searchParams }: PageProps<"/">) {
  const { site: selected } = await loadSiteParam(searchParams);
  const [user, site] = await Promise.all([getCurrentUser(), getCurrentSite(selected)]);
  // TODO(P1-32, #62): take the range from the URL; the top bar's picker does not change it yet.
  const data = site ? await getDashboardData(site.id, "30d") : emptyDashboard;

  return (
    <div className="flex w-full flex-col gap-6 px-6 pt-8 pb-12 lg:px-10 fit:grid fit:h-full fit:grid-rows-[auto_auto_minmax(15rem,1.35fr)_minmax(12rem,1fr)] fit:gap-5 fit:pt-7 fit:pb-7 compact:gap-4 compact:pt-5 compact:pb-5">
      <PageHeader
        title={t("dashboard.welcome", { name: user.name })}
        subtitle={t("dashboard.subtitle")}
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
