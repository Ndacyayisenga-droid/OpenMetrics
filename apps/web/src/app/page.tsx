import { CountryCard } from "@/components/dashboard/CountryCard";
import { DevicesCard } from "@/components/dashboard/DevicesCard";
import { RecentEventsCard } from "@/components/dashboard/RecentEventsCard";
import { StatCard } from "@/components/dashboard/StatCard";
import { StatusIndicator } from "@/components/dashboard/StatusIndicator";
import { TopPagesCard } from "@/components/dashboard/TopPagesCard";
import { TrafficOverviewCard } from "@/components/dashboard/TrafficOverviewCard";
import { PageHeader } from "@/components/common/PageHeader";
import { currentUser, stats } from "@/lib/dashboard-data";
import { t } from "@/lib/messages";

export default function DashboardPage() {
  return (
    <div className="flex w-full flex-col gap-6 px-6 pt-8 pb-12 lg:px-10 fit:grid fit:h-full fit:grid-rows-[auto_auto_minmax(15rem,1.35fr)_minmax(12rem,1fr)] fit:gap-5 fit:pt-7 fit:pb-7 compact:gap-4 compact:pt-5 compact:pb-5">
      <PageHeader
        title={t("dashboard.welcome", { name: currentUser.name })}
        subtitle={t("dashboard.subtitle")}
        actions={<StatusIndicator />}
      />

      <section className="grid gap-5 sm:grid-cols-2 xl:grid-cols-4 compact:gap-4">
        {stats.map((metric) => (
          <StatCard key={metric.id} metric={metric} />
        ))}
      </section>

      <section className="grid gap-5 xl:grid-cols-[1.3fr_1fr] fit:min-h-0 compact:gap-4">
        <TrafficOverviewCard />
        <CountryCard />
      </section>

      <section className="grid gap-5 md:grid-cols-2 xl:grid-cols-[1fr_1.05fr_1fr] fit:min-h-0 compact:gap-4">
        <TopPagesCard />
        <DevicesCard />
        <RecentEventsCard />
      </section>
    </div>
  );
}
