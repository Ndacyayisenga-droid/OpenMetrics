import { FlaskConical } from "lucide-react";
import { Badge } from "@/components/ui/badge";
import { t } from "@/lib/messages";
import { cn } from "@/lib/utils";

/**
 * Marks a card or value whose figures are sample data, not the user's own, until its feature exists.
 * Remove it together with the sample data (see the TODOs in src/lib/data/mock-only.ts and src/lib/app-data.ts).
 */
export function SampleDataBadge({ className }: { className?: string }) {
  return (
    <Badge variant="outline" className={cn("border-amber-300 bg-amber-50 font-normal text-amber-900", className)}>
      {t("sample.badge")}
    </Badge>
  );
}

/** Says at the top of a page that everything on it is sample data. */
export function SampleDataNotice() {
  return (
    <p
      role="note"
      className="flex items-start gap-2.5 rounded-lg border border-amber-200 bg-amber-50 px-4 py-3 text-sm text-amber-950"
    >
      <FlaskConical className="mt-0.5 size-4 shrink-0 text-amber-700" aria-hidden />
      <span>
        <span className="font-medium">{t("sample.noticeTitle")}</span> {t("sample.noticeText")}
      </span>
    </p>
  );
}
