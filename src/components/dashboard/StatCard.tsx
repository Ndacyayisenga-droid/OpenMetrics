import { ArrowUp, Eye, FileText, Target, Users } from "lucide-react";
import type { LucideIcon } from "lucide-react";
import { Card } from "@/components/ui/card";
import { Sparkline } from "@/components/dashboard/Sparkline";
import { tones } from "@/components/dashboard/tones";
import type { StatMetric } from "@/lib/dashboard-data";
import { formatNumber, t } from "@/lib/messages";
import { cn } from "@/lib/utils";

const icons: Record<string, LucideIcon> = {
  totalVisitors: Eye,
  uniqueVisitors: Users,
  pageviews: FileText,
  conversions: Target,
};

export function StatCard({ metric }: { metric: StatMetric }) {
  const tone = tones[metric.tone];
  const Icon = icons[metric.id] ?? Eye;
  const change = `+${metric.change.toFixed(1)}%`;

  return (
    <Card className="gap-3 px-6 pt-5 pb-4 compact:gap-2 compact:pt-4 compact:pb-3">
      <div className="flex items-center gap-3">
        <span className={cn("grid size-8 place-items-center rounded-full", tone.iconBg)}>
          <Icon className={cn("size-4", tone.iconFg)} strokeWidth={2} aria-hidden />
        </span>
        <h2 className="text-sm text-muted-foreground">{t(metric.labelKey)}</h2>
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
