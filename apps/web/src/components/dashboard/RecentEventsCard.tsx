import { Activity, Check, Code, Play } from "lucide-react";
import type { LucideIcon } from "lucide-react";
import { EmptyState, InstallTrackingLink } from "@/components/common/EmptyState";
import { Panel, ViewAllLink } from "@/components/common/Panel";
import { SampleDataBadge } from "@/components/common/SampleData";
import type { EventKind, RecentEvent } from "@/lib/data/types";
import { t } from "@/lib/messages";
import { cn } from "@/lib/utils";

const kindStyle: Record<EventKind, { icon: LucideIcon; className: string }> = {
  conversion: { icon: Check, className: "bg-emerald-100 text-emerald-600" },
  pageview: { icon: Play, className: "bg-blue-100 text-chart-1 [&>svg]:fill-current" },
  custom: { icon: Code, className: "bg-violet-100 text-violet-600" },
};

/** `sample` marks the events as sample data, until the Explorer feed exists. */
export function RecentEventsCard({ events, sample = false }: { events: readonly RecentEvent[]; sample?: boolean }) {
  return (
    <Panel
      title={t("events.title")}
      action={
        <span className="flex items-center gap-3">
          {sample && <SampleDataBadge />}
          <ViewAllLink href="/events" />
        </span>
      }
      className="fit:min-h-0"
      contentClassName="fit:min-h-0 fit:flex-1"
    >
      {events.length === 0 ? (
        <EmptyState
          icon={Activity}
          title={t("empty.noEvents.title")}
          description={t("empty.noEvents.text")}
          action={<InstallTrackingLink />}
        />
      ) : (
        <ul className="flex flex-col gap-3.5 fit:h-full fit:justify-around fit:gap-1">
          {events.map((event) => {
            const { icon: Icon, className } = kindStyle[event.kind];
            return (
              <li key={event.id} className="flex items-center gap-3.5">
                <span className={cn("grid size-6 place-items-center rounded-full", className)}>
                  <Icon className="size-3" strokeWidth={2.5} aria-hidden />
                </span>
                <span className="flex-1 text-sm">{event.name}</span>
                <span className="text-[13px] text-muted-foreground">
                  {t("time.minutesAgo", { count: event.minutesAgo })}
                </span>
              </li>
            );
          })}
        </ul>
      )}
    </Panel>
  );
}
