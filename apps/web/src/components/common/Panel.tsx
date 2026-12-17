import Link from "next/link";
import { ArrowRight } from "lucide-react";
import type { ReactNode } from "react";
import { Card, CardAction, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { t } from "@/lib/messages";
import { cn } from "@/lib/utils";

interface PanelProps {
  title: string;
  action?: ReactNode;
  /** Shown right after the title, for example a {@link MetricInfo} button. */
  info?: ReactNode;
  children: ReactNode;
  className?: string;
  contentClassName?: string;
}

/** Standard titled card used across every page. */
export function Panel({ title, action, info, children, className, contentClassName }: PanelProps) {
  return (
    <Card className={cn("gap-5 py-6 compact:gap-3 compact:py-4", className)}>
      <CardHeader className="px-6">
        <CardTitle className="flex items-center gap-1 text-base font-medium">
          {title}
          {info}
        </CardTitle>
        {action && <CardAction className="self-center">{action}</CardAction>}
      </CardHeader>
      <CardContent className={cn("px-6", contentClassName)}>{children}</CardContent>
    </Card>
  );
}

export function ViewAllLink({ href, label = t("common.viewAll") }: { href: string; label?: string }) {
  return (
    <Link
      href={href}
      className="flex items-center gap-1 text-[13px] text-link hover:underline"
    >
      {label}
      <ArrowRight className="size-3.5" aria-hidden />
    </Link>
  );
}
