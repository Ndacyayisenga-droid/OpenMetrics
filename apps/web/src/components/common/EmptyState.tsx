import Link from "next/link";
import type { LucideIcon } from "lucide-react";
import type { ReactNode } from "react";
import { buttonVariants } from "@/components/ui/button";
import { t } from "@/lib/messages";
import { cn } from "@/lib/utils";

interface EmptyStateProps {
  icon: LucideIcon;
  title: string;
  description?: string;
  /** Optional next step, e.g. a link to the install instructions or a "create" button. */
  action?: ReactNode;
  className?: string;
}

/**
 * Shown instead of a list, table or chart that has no data yet. It explains why
 * the area is empty and, where possible, what to do next.
 */
export function EmptyState({ icon: Icon, title, description, action, className }: EmptyStateProps) {
  return (
    <div
      data-slot="empty-state"
      className={cn(
        "flex h-full min-h-40 flex-col items-center justify-center gap-2 px-4 py-8 text-center",
        className,
      )}
    >
      <span className="mb-1 grid size-10 place-items-center rounded-full bg-muted text-muted-foreground">
        <Icon className="size-5" strokeWidth={1.75} aria-hidden />
      </span>
      <p className="text-sm font-medium">{title}</p>
      {description && <p className="max-w-xs text-[13px] text-muted-foreground">{description}</p>}
      {action && <div className="mt-2">{action}</div>}
    </div>
  );
}

/** Link to the tracking-script snippet, the next step whenever no data has arrived yet. */
export function InstallTrackingLink() {
  return (
    <Link href="/developers" className={cn(buttonVariants({ variant: "outline" }), "h-8 px-3 font-normal")}>
      {t("empty.install")}
    </Link>
  );
}
