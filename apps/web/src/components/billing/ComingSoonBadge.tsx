import { Badge } from "@/components/ui/badge";
import { t } from "@/lib/messages";
import { cn } from "@/lib/utils";

/** Marks a feature that is planned but not offered yet, such as plans and payment before Phase 5. */
export function ComingSoonBadge({ className }: { className?: string }) {
  return (
    <Badge variant="outline" className={cn("border-violet-200 bg-violet-50 font-normal text-violet-700", className)}>
      {t("common.comingSoon")}
    </Badge>
  );
}
