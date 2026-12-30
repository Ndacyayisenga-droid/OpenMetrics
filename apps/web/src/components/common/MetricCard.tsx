import type { LucideIcon } from "lucide-react";
import type { ReactNode } from "react";
import { Card } from "@/components/ui/card";
import { cn } from "@/lib/utils";
import type { ChangeUnit } from "@/lib/data/types";
import { formatChangeAmount } from "@/lib/format-change";

interface MetricCardProps {
  icon: LucideIcon;
  iconClassName: string;
  label: string;
  value: ReactNode;
  footer?: ReactNode;
  /** Shown right after the label, for example a {@link MetricInfo} button. */
  info?: ReactNode;
}

/** Icon + label + large value tile used on secondary pages. */
export function MetricCard({ icon: Icon, iconClassName, label, value, footer, info }: MetricCardProps) {
  return (
    <Card className="flex-row items-start gap-4 px-6 py-6">
      <span className={cn("grid size-10 shrink-0 place-items-center rounded-full", iconClassName)}>
        <Icon className="size-[18px]" strokeWidth={2} aria-hidden />
      </span>
      <div className="flex flex-col gap-1.5">
        <p className="flex items-center gap-1 text-sm text-muted-foreground">
          {label}
          {info}
        </p>
        <p className="text-2xl leading-tight font-normal tracking-tight tabular-nums">{value}</p>
        {footer && <div className="text-[13px] text-muted-foreground">{footer}</div>}
      </div>
    </Card>
  );
}

/**
 * A change with one decimal: "↑ 7.0%" in green, "↓ 3.0%" in red, "0.0%" in grey; a rate's change in percentage points,
 * "↑ 2.0 pp". With `lowerIsBetter`, such as for a bounce rate, a rise is red and a fall green.
 */
export function ChangeBadge({
  value,
  unit = "percent",
  lowerIsBetter = false,
  title,
}: {
  value: number;
  unit?: ChangeUnit;
  lowerIsBetter?: boolean;
  /** What the change compares with, as a tooltip. */
  title?: string;
}) {
  const arrow = value > 0 ? "↑ " : value < 0 ? "↓ " : "";
  const good = lowerIsBetter ? value < 0 : value > 0;
  const tone = value === 0 ? "text-muted-foreground" : good ? "text-success" : "text-destructive";
  return (
    <span className={cn(tone, "tabular-nums")} title={title}>
      {`${arrow}${formatChangeAmount(value, unit)}`}
    </span>
  );
}
