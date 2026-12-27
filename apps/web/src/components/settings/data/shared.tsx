"use client";

import { useRouter } from "next/navigation";
import { useEffect, type ReactNode } from "react";
import { Label } from "@/components/ui/label";
import { formatDateTime, formatNumber, t, type MessageKey } from "@/lib/messages";
import { cn } from "@/lib/utils";

/** How often an open export or import is checked again, in milliseconds. */
export const REFRESH_MS = 5_000;

/** Reloads the page's data every {@link REFRESH_MS} while `active`, so a running export or import shows its progress. */
export function useRefreshWhile(active: boolean): void {
  const router = useRouter();
  useEffect(() => {
    if (!active) return;
    const timer = setInterval(() => router.refresh(), REFRESH_MS);
    return () => clearInterval(timer);
  }, [active, router]);
}

type Tone = "neutral" | "progress" | "success" | "failure";

const TONES: Record<Tone, string> = {
  neutral: "border-border bg-muted text-muted-foreground",
  progress: "border-sky-200 bg-sky-50 text-sky-800",
  success: "border-emerald-200 bg-emerald-50 text-emerald-800",
  failure: "border-red-200 bg-red-50 text-red-800",
};

const STATUS: Record<string, { label: MessageKey; tone: Tone }> = {
  awaiting_upload: { label: "dataStatus.awaitingUpload", tone: "neutral" },
  queued: { label: "dataStatus.queued", tone: "progress" },
  running: { label: "dataStatus.running", tone: "progress" },
  succeeded: { label: "dataStatus.succeeded", tone: "success" },
  failed: { label: "dataStatus.failed", tone: "failure" },
  cancelled: { label: "dataStatus.cancelled", tone: "neutral" },
  expired: { label: "dataStatus.expired", tone: "neutral" },
  requested: { label: "dataStatus.requested", tone: "progress" },
  scheduled: { label: "dataStatus.scheduled", tone: "progress" },
  verifying: { label: "dataStatus.verifying", tone: "progress" },
  completed: { label: "dataStatus.completed", tone: "success" },
};

/** The state of an export, import or deletion, in words and colour. */
export function StatusBadge({ status }: { status: string }) {
  const known = STATUS[status];
  return (
    <span
      className={cn(
        "inline-flex items-center rounded-full border px-2 py-0.5 text-xs whitespace-nowrap",
        TONES[known?.tone ?? "neutral"],
      )}
    >
      {known ? t(known.label) : status}
    </span>
  );
}

/** "Dec 12, 10:00:05 UTC". */
export const formatInstant = (iso: string) => t("dataSettings.utc", { time: formatDateTime(iso) });

/** "1.5 MB" for a size in bytes. */
export function formatBytes(bytes: number): string {
  const units = ["B", "KB", "MB", "GB"] as const;
  let value = bytes;
  let unit = 0;
  while (value >= 1000 && unit < units.length - 1) {
    value /= 1000;
    unit++;
  }
  return `${unit === 0 ? formatNumber(value) : value.toFixed(1)} ${units[unit]}`;
}

/** A labelled control of the data forms. */
export function Field({ id, label, children, hint }: { id: string; label: string; children: ReactNode; hint?: string }) {
  return (
    <div className="flex min-w-0 flex-col gap-1.5">
      <Label htmlFor={id} className="font-normal">
        {label}
      </Label>
      {children}
      {hint && (
        <p id={`${id}-hint`} className="text-xs text-muted-foreground">
          {hint}
        </p>
      )}
    </div>
  );
}

/** The outcome of the last action of a card, read out by screen readers. */
export function StatusLine({ status }: { status: { ok: boolean; message: MessageKey } | null }) {
  return (
    <p role="status" className={cn("text-[13px]", status?.ok === false ? "text-destructive" : "text-emerald-700")}>
      {status ? t(status.message) : ""}
    </p>
  );
}

/** Said instead of a list that could not be loaded, or that is empty. */
export function ListNote({ children }: { children: ReactNode }) {
  return <p className="text-[13px] text-muted-foreground">{children}</p>;
}

export const primaryButton = "h-9 bg-violet-600 font-normal text-white hover:bg-violet-700";
