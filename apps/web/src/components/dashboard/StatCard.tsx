import {
  ArrowDown,
  ArrowUp,
  CalendarDays,
  Eye,
  FileText,
  Layers,
  LogOut,
  MousePointerClick,
  Route,
  Target,
  Timer,
  Users,
} from "lucide-react";
import type { LucideIcon } from "lucide-react";
import { MetricInfo } from "@/components/common/MetricInfo";
import { Card } from "@/components/ui/card";
import { Sparkline } from "@/components/dashboard/Sparkline";
import { tones } from "@/components/dashboard/tones";
import type { StatMetric } from "@/lib/data/types";
import { formatChange } from "@/lib/format-change";
import { formatDuration, formatNumber, formatPercent, t } from "@/lib/messages";
import { cn } from "@/lib/utils";

const icons: Record<string, LucideIcon> = {
  visitors: Users,
  visits: Route,
  bounceRate: LogOut,
  avgDailyVisitors: CalendarDays,
  pageviews: FileText,
  customEvents: MousePointerClick,
  conversions: Target,
  visitDuration: Timer,
  viewsPerVisit: Layers,
};

export function StatCard({ metric }: { metric: StatMetric }) {
  const tone = tones[metric.tone];
  const Icon = icons[metric.id] ?? Eye;
  // Without a comparison there is no change to show.
  const delta = metric.change ?? 0;
  // Signed, with a typographic minus: "+12.5%", "−3.0%", "0.0%"; a rate's change in percentage points: "+2.0 pp".
  const change = formatChange(delta, metric.changeUnit);
  const Trend = delta > 0 ? ArrowUp : delta < 0 ? ArrowDown : null;
  // For a metric where lower is better (bounce rate), a rise is the bad news.
  const good = metric.lowerIsBetter ? delta < 0 : delta > 0;
  const bad = metric.lowerIsBetter ? delta > 0 : delta < 0;
  const label = t(metric.labelKey);
  const value =
    metric.value == null
      ? "–"
      : metric.format === "percent"
        ? formatPercent(metric.value)
        : metric.format === "duration"
          ? formatDuration(metric.value)
          : formatNumber(metric.value);

  return (
    <Card className="gap-3 px-6 pt-5 pb-4 compact:gap-2 compact:pt-4 compact:pb-3">
      <div className="flex items-center gap-3">
        <span className={cn("grid size-8 place-items-center rounded-full", tone.iconBg)}>
          <Icon className={cn("size-4", tone.iconFg)} strokeWidth={2} aria-hidden />
        </span>
        <h2 className="text-sm text-muted-foreground">{label}</h2>
        <MetricInfo ids={[metric.glossary]} label={label} className="-ml-2" />
      </div>
      <div className="flex items-baseline gap-3">
        <p className="text-[28px] leading-none font-normal tracking-tight tabular-nums compact:text-2xl">
          {value}
        </p>
        {metric.change !== null && (
          <p
            className={cn(
              "flex items-center gap-0.5 text-[13px] tabular-nums",
              good ? "text-success" : bad ? "text-destructive" : "text-muted-foreground",
            )}
            title={t("stats.changeLabel", { change, period: metric.comparedWith ?? "" })}
          >
            {Trend && <Trend className="size-3.5" strokeWidth={2} aria-hidden />}
            {change}
          </p>
        )}
      </div>
      <Sparkline data={metric.trend} color={tone.stroke} />
    </Card>
  );
}
