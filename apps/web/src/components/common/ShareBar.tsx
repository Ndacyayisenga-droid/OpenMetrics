import { Progress as ProgressPrimitive } from "@base-ui/react/progress";
import { ProgressIndicator, ProgressTrack } from "@/components/ui/progress";
import { cn } from "@/lib/utils";

interface ShareBarProps {
  value: number;
  /** Value that maps to a full bar. */
  max?: number;
  label: string;
  className?: string;
  indicatorClassName?: string;
}

export function ShareBar({ value, max = 100, label, className, indicatorClassName }: ShareBarProps) {
  return (
    <ProgressPrimitive.Root value={value} max={max} aria-label={label} className={cn("w-full", className)}>
      <ProgressTrack className="h-1.5 bg-muted">
        <ProgressIndicator className={cn("rounded-full bg-chart-1/85", indicatorClassName)} />
      </ProgressTrack>
    </ProgressPrimitive.Root>
  );
}
