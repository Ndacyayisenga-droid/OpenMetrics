import { SampleDataBadge } from "@/components/common/SampleData";
import { t } from "@/lib/messages";

// TODO(P1-48, #78): a status from monitoring; until then it is marked as sample data.

export function StatusIndicator() {
  return (
    <p className="flex items-center gap-2 text-[13px] text-success" role="status">
      <span className="relative flex size-2">
        <span className="absolute inline-flex size-full animate-ping rounded-full bg-success opacity-40" />
        <span className="relative inline-flex size-2 rounded-full bg-success" />
      </span>
      {t("dashboard.status")}
      <svg viewBox="0 0 64 16" className="ml-1 h-4 w-14" aria-hidden>
        <path
          d="M1 12 C8 11 12 7 18 8 S28 13 34 9 S44 3 50 6 S58 8 63 7"
          fill="none"
          stroke="currentColor"
          strokeWidth="1.25"
          strokeLinecap="round"
          opacity="0.6"
        />
      </svg>
      <SampleDataBadge className="ml-1" />
    </p>
  );
}
