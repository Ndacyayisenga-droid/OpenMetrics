import type { LucideIcon } from "lucide-react";
import type { ReactNode } from "react";
import { Card } from "@/components/ui/card";
import { cn } from "@/lib/utils";

interface MetricCardProps {
  icon: LucideIcon;
  iconClassName: string;
  label: string;
  value: ReactNode;
  footer?: ReactNode;
}

/** Icon + label + large value tile used on secondary pages. */
export function MetricCard({ icon: Icon, iconClassName, label, value, footer }: MetricCardProps) {
  return (
    <Card className="flex-row items-start gap-4 px-6 py-6">
      <span className={cn("grid size-10 shrink-0 place-items-center rounded-full", iconClassName)}>
        <Icon className="size-[18px]" strokeWidth={2} aria-hidden />
      </span>
      <div className="flex flex-col gap-1.5">
        <p className="text-sm text-muted-foreground">{label}</p>
        <p className="text-2xl leading-tight font-normal tracking-tight tabular-nums">{value}</p>
        {footer && <div className="text-[13px] text-muted-foreground">{footer}</div>}
      </div>
    </Card>
  );
}

export function ChangeBadge({ value }: { value: number }) {
  return <span className="text-success tabular-nums">↑ {value.toFixed(1)}%</span>;
}
