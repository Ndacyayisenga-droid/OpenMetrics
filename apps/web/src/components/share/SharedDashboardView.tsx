import Link from "next/link";
import { FileText, Globe, Link2, Target } from "lucide-react";
import { DonutChart } from "@/components/common/DonutChart";
import { EmptyState } from "@/components/common/EmptyState";
import { Panel } from "@/components/common/Panel";
import { rangeCaption } from "@/components/common/StatsRange";
import { BrowsersCard } from "@/components/dashboard/BrowsersCard";
import { CountryCard } from "@/components/dashboard/CountryCard";
import { DevicesCard } from "@/components/dashboard/DevicesCard";
import { StatCard } from "@/components/dashboard/StatCard";
import { TrafficOverviewCard } from "@/components/dashboard/TrafficOverviewCard";
import { NoFilters } from "@/components/filters/FilterButton";
import { channelSlices } from "@/components/reports/channels";
import { BreakdownList } from "@/components/reports/BreakdownList";
import { formatNumber, formatPercent, t } from "@/lib/messages";
import { SHARED_RANGES, type SharedRange, type SharedView } from "@/lib/shared-dashboard";
import { cn } from "@/lib/utils";

/**
 * The read-only dashboard of a shared link: only the views it shares, for one of the preset ranges. No navigation,
 * filters or links into the app: the visitor has no account.
 */
export function SharedDashboardView({ view, range }: { view: SharedView; range: SharedRange }) {
  return (
    <NoFilters>
      <div className="flex flex-col gap-5">
        <header className="flex flex-wrap items-end justify-between gap-4">
          <div>
            <h1 className="text-2xl font-medium">{view.siteName}</h1>
            <p className="text-sm text-muted-foreground">{rangeCaption(view.range)}</p>
          </div>
          <nav aria-label={t("share.ranges")}>
            <ul className="flex flex-wrap gap-1.5">
              {SHARED_RANGES.map((value) => (
                <li key={value}>
                  <Link
                    href={`?range=${value}`}
                    aria-current={value === range ? "page" : undefined}
                    prefetch={false}
                    className={cn(
                      "inline-flex h-8 items-center rounded-md border px-2.5 text-[13px]",
                      value === range
                        ? "border-violet-600 bg-violet-600 text-white"
                        : "border-border bg-background hover:bg-muted",
                    )}
                  >
                    {t(`topbar.range.${value}`)}
                  </Link>
                </li>
              ))}
            </ul>
          </nav>
        </header>

        {view.stats && (
          <section aria-label={t("share.totals")} className="grid gap-5 sm:grid-cols-2 xl:grid-cols-4">
            {view.stats.map((metric) => (
              <StatCard key={metric.id} metric={metric} />
            ))}
          </section>
        )}
        {view.traffic && <TrafficOverviewCard data={view.traffic} />}

        <div className="grid gap-5 xl:grid-cols-2">
          {view.channels && (
            <Panel title={t("acquisition.channels")} contentClassName="flex flex-1 items-center">
              <DonutChart slices={channelSlices(view.channels)} />
            </Panel>
          )}
          {view.sources && (
            <Panel title={t("acquisition.sources")}>
              <BreakdownList icon={Link2} rows={view.sources} noneKey="acquisition.direct" />
            </Panel>
          )}
          {view.pages && (
            <Panel title={t("topPages.title")}>
              <BreakdownList icon={FileText} rows={view.pages} noneKey="acquisition.none" />
            </Panel>
          )}
          {view.countries && <CountryCard items={view.countries} />}
          {view.places && (
            <Panel title={t("share.countries")}>
              <BreakdownList icon={Globe} rows={view.places} noneKey="locations.unknown" />
            </Panel>
          )}
          {view.devices && <DevicesCard items={view.devices} />}
          {view.browsers && view.os && <BrowsersCard browsers={view.browsers} os={view.os} />}
          {view.goals && <GoalsPanel goals={view.goals} />}
        </div>
        <p className="text-center text-xs text-muted-foreground">{t("share.footer")}</p>
      </div>
    </NoFilters>
  );
}

function GoalsPanel({ goals }: { goals: NonNullable<SharedView["goals"]> }) {
  return (
    <Panel title={t("goalsPage.yourGoals")}>
      {goals.length === 0 ? (
        <EmptyState icon={Target} title={t("empty.noGoals.title")} description={t("share.noGoals")} />
      ) : (
        <table className="w-full text-sm">
          <thead>
            <tr className="text-left text-[13px] text-muted-foreground">
              <th scope="col" className="pb-2 font-normal">{t("share.goal")}</th>
              <th scope="col" className="pb-2 text-right font-normal">{t("stats.conversions")}</th>
              <th scope="col" className="pb-2 text-right font-normal">{t("share.conversionRate")}</th>
            </tr>
          </thead>
          <tbody className="divide-y divide-border">
            {goals.map((goal) => (
              <tr key={goal.name}>
                <th scope="row" className="py-2 pr-4 text-left font-normal">{goal.name}</th>
                <td className="py-2 text-right tabular-nums">{formatNumber(goal.conversions)}</td>
                <td className="py-2 text-right tabular-nums">{goal.rate === null ? "–" : formatPercent(goal.rate)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </Panel>
  );
}
