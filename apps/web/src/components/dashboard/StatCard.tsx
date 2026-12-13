import { ArrowUp, CalendarDays, Eye, FileText, Info, MousePointerClick, Users } from "lucide-react";
import type { LucideIcon } from "lucide-react";
import { Card } from "@/components/ui/card";
import { Popover, PopoverContent, PopoverTrigger } from "@/components/ui/popover";
import { Sparkline } from "@/components/dashboard/Sparkline";
import { tones } from "@/components/dashboard/tones";
import type { StatMetric } from "@/lib/dashboard-data";
import { formatNumber, t } from "@/lib/messages";
import { cn } from "@/lib/utils";

const icons: Record<string, LucideIcon> = {
  visitors: Users,
  avgDailyVisitors: CalendarDays,
  pageviews: FileText,
  customEvents: MousePointerClick,
};

export function StatCard({ metric }: { metric: StatMetric }) {
  const tone = tones[metric.tone];
  const Icon = icons[metric.id] ?? Eye;
  const change = `+${metric.change.toFixed(1)}%`;
  const label = t(metric.labelKey);

  return (
    <Card className="gap-3 px-6 pt-5 pb-4 compact:gap-2 compact:pt-4 compact:pb-3">
      <div className="flex items-center gap-3">
        <span className={cn("grid size-8 place-items-center rounded-full", tone.iconBg)}>
          <Icon className={cn("size-4", tone.iconFg)} strokeWidth={2} aria-hidden />
        </span>
        <h2 className="text-sm text-muted-foreground">{label}</h2>
        <Popover>
          {/* openOnHover keeps the desktop tooltip feel; a tap or Enter opens it everywhere else. */}
          <PopoverTrigger
            openOnHover
            delay={150}
            aria-label={t("stats.about", { metric: label })}
            className="-ml-2 grid size-6 place-items-center rounded-full text-muted-foreground transition-colors outline-none hover:text-foreground focus-visible:ring-3 focus-visible:ring-ring/50"
          >
            <Info className="size-3.5" strokeWidth={2} aria-hidden />
          </PopoverTrigger>
          <PopoverContent side="top" className="w-64 text-xs leading-relaxed">
            {t(metric.definitionKey)}
          </PopoverContent>
        </Popover>
      </div>
      <div className="flex items-baseline gap-3">
        <p className="text-[28px] leading-none font-normal tracking-tight tabular-nums compact:text-2xl">
          {formatNumber(metric.value)}
        </p>
        <p
          className="flex items-center gap-0.5 text-[13px] text-success tabular-nums"
          title={t("stats.changeLabel", { change })}
        >
          <ArrowUp className="size-3.5" strokeWidth={2} aria-hidden />
          {metric.change.toFixed(1)}%
        </p>
      </div>
      <Sparkline data={metric.trend} color={tone.stroke} />
    </Card>
  );
}
