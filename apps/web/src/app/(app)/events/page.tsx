import type { Metadata } from "next";
import { CircleCheck, Sparkles, Zap } from "lucide-react";
import { ChangeBadge, MetricCard } from "@/components/common/MetricCard";
import { PageHeader, PageShell } from "@/components/common/PageHeader";
import { SampleDataNotice } from "@/components/common/SampleData";
import { EventBreakdown } from "@/components/events/EventBreakdown";
import { EventExplorer } from "@/components/events/EventExplorer";
import { EventsTrendCard } from "@/components/events/EventsTrendCard";
import { SendTestEventButton } from "@/components/events/SendTestEventButton";
// TODO(P1-33, #63): event counts from the stats API; property analysis in Phase 3.
import { eventStats } from "@/lib/app-data";
import { toSiteOption } from "@/lib/data/mappers";
import { getCurrentSite } from "@/lib/data/sites";
import { formatNumber, formatPercent, t } from "@/lib/messages";
import { loadSiteParam } from "@/lib/search-params";

export const metadata: Metadata = { title: t("eventsPage.title") };

export default async function EventsPage({ searchParams }: PageProps<"/events">) {
  const { site: selected } = await loadSiteParam(searchParams);
  const site = await getCurrentSite(selected);

  return (
    <PageShell>
      <PageHeader
        title={t("eventsPage.title")}
        subtitle={t("eventsPage.subtitle")}
        actions={site && <SendTestEventButton site={toSiteOption(site).label} />}
      />
      {/* TODO(P1-33, #63; P3-11, #118): remove once the page shows real events. */}
      <SampleDataNotice />

      <section className="grid gap-5 md:grid-cols-3">
        <MetricCard
          icon={Zap}
          iconClassName="bg-blue-100 text-blue-600"
          label={t("eventsPage.totalEvents")}
          value={formatNumber(eventStats.total.value)}
          footer={<ChangeBadge value={eventStats.total.change} />}
        />
        <MetricCard
          icon={CircleCheck}
          iconClassName="bg-emerald-100 text-emerald-600"
          label={t("eventsPage.uniqueEvents")}
          value={formatNumber(eventStats.unique.value)}
          footer={<ChangeBadge value={eventStats.unique.change} />}
        />
        <MetricCard
          icon={Sparkles}
          iconClassName="bg-violet-100 text-violet-600"
          label={t("eventsPage.topEvent")}
          value={eventStats.top.name}
          footer={`(${formatPercent(eventStats.top.share)})`}
        />
      </section>

      <section className="grid gap-5 xl:grid-cols-[1.45fr_1fr]">
        <EventsTrendCard />
        <EventBreakdown />
      </section>

      <EventExplorer />
    </PageShell>
  );
}
