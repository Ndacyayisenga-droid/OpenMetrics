import { Card } from "@/components/ui/card";
import { Skeleton } from "@/components/ui/skeleton";
import { t } from "@/lib/messages";
import { cn } from "@/lib/utils";

interface PageSkeletonProps {
  /** Number of stat cards below the header (0 for none). */
  stats?: number;
  /** "dashboard" mirrors the dashboard grid; "page" is a header plus one or two panels. */
  layout?: "dashboard" | "page";
  /** For "page": show a second, narrower panel next to the main one. */
  sidePanel?: boolean;
}

/** Pulsing placeholder; the pulse is switched off for people who prefer reduced motion. */
function Bone({ className }: { className?: string }) {
  return <Skeleton className={cn("motion-reduce:animate-none", className)} />;
}

function StatCardSkeleton() {
  return (
    <Card className="gap-3 px-6 py-5">
      <div className="flex items-center gap-3">
        <Bone className="size-8 rounded-full" />
        <Bone className="h-4 w-24" />
      </div>
      <Bone className="h-7 w-28" />
      <Bone className="h-4 w-16" />
    </Card>
  );
}

function PanelSkeleton({ className }: { className?: string }) {
  return (
    <Card className={cn("gap-4 px-6 py-5", className)}>
      <Bone className="h-5 w-40" />
      <Bone className="min-h-48 w-full flex-1" />
    </Card>
  );
}

/**
 * Loading placeholder for a whole page, used by the routes' `loading.tsx` files.
 * Screen readers hear a single "Loading…" status instead of the decorative shapes.
 */
export function PageSkeleton({ stats = 0, layout = "page", sidePanel = false }: PageSkeletonProps) {
  const statGrid =
    stats >= 8
      ? "sm:grid-cols-2 lg:grid-cols-4"
      : stats >= 6
      ? "sm:grid-cols-2 lg:grid-cols-3 2xl:grid-cols-6"
      : stats >= 4
        ? "sm:grid-cols-2 xl:grid-cols-4"
        : stats === 3
          ? "md:grid-cols-3"
          : "sm:grid-cols-2";

  return (
    <div
      role="status"
      aria-live="polite"
      className={cn(
        "flex w-full flex-col px-6 pt-8 pb-12 lg:px-10",
        layout === "dashboard" ? "gap-6" : "gap-7",
      )}
    >
      <span className="sr-only">{t("common.loading")}</span>

      <div aria-hidden className="contents">
        <div className="flex flex-col gap-2.5">
          <Bone className="h-8 w-64 max-w-full" />
          <Bone className="h-4 w-96 max-w-full" />
        </div>

        {stats > 0 && (
          <div className={cn("grid gap-5", statGrid)}>
            {Array.from({ length: stats }, (_, i) => (
              <StatCardSkeleton key={i} />
            ))}
          </div>
        )}

        {layout === "dashboard" ? (
          <>
            <div className="grid gap-5 xl:grid-cols-[1.3fr_1fr]">
              <PanelSkeleton className="min-h-72" />
              <PanelSkeleton className="min-h-72" />
            </div>
            <div className="grid gap-5 md:grid-cols-2 xl:grid-cols-[1fr_1.05fr_1fr]">
              <PanelSkeleton />
              <PanelSkeleton />
              <PanelSkeleton />
            </div>
          </>
        ) : (
          <div className={cn("grid gap-5", sidePanel && "xl:grid-cols-[1.6fr_1fr]")}>
            <PanelSkeleton className="min-h-80" />
            {sidePanel && <PanelSkeleton className="min-h-80" />}
          </div>
        )}
      </div>
    </div>
  );
}
