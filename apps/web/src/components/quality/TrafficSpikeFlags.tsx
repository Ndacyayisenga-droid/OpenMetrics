"use client";

import { useRef, useState, useTransition } from "react";
import { Activity, CircleCheck } from "lucide-react";
import { Button } from "@/components/ui/button";
import {
  Dialog,
  DialogClose,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";
import { deleteSpikeDay } from "@/lib/data/spike-actions";
import type { TrafficSpike } from "@/lib/data/types";
import { formatLongDate, formatNumber, t, type MessageKey } from "@/lib/messages";
import { DEFAULT_ENVIRONMENT } from "@/lib/search-params";

interface TrafficSpikeFlagsProps {
  siteId: string;
  /** The environment; production when null. */
  environment: string | null;
  spikes: TrafficSpike[];
  /** Whether to say so when no day is flagged; otherwise nothing is shown. */
  showEmpty?: boolean;
}

const hour = (value: number): string => `${String(value).padStart(2, "0")}:00`;

/**
 * The days of the last 30 with far more traffic than normal, each with a shortcut that requests the deletion of
 * that day's events after asking.
 */
export function TrafficSpikeFlags({ siteId, environment, spikes, showEmpty = false }: TrafficSpikeFlagsProps) {
  const [confirming, setConfirming] = useState<TrafficSpike | null>(null);
  const [requested, setRequested] = useState<string[]>([]);
  if (spikes.length === 0) {
    if (!showEmpty) return null;
    return (
      <section
        aria-label={t("spikes.title")}
        className="flex items-center gap-3 rounded-xl border border-border px-5 py-4 text-[13px] text-muted-foreground"
      >
        <CircleCheck aria-hidden className="size-4 text-emerald-600" />
        {t("spikes.none")}
      </section>
    );
  }
  return (
    <section
      aria-label={t("spikes.title")}
      className="flex flex-col gap-3 rounded-xl border border-amber-300 bg-amber-50 px-5 py-4 dark:border-amber-900 dark:bg-amber-950/40"
    >
      <div className="flex items-center gap-2 text-sm font-medium text-amber-900 dark:text-amber-200">
        <Activity aria-hidden className="size-4" />
        {t("spikes.title")}
      </div>
      <p className="text-[13px] text-amber-900/80 dark:text-amber-200/80">{t("spikes.rule")}</p>
      <ul className="flex flex-col gap-2">
        {spikes.map((spike) => (
          <li key={spike.date} className="flex flex-wrap items-center justify-between gap-3 text-[13px]">
            <span>
              <span className="font-medium">{formatLongDate(spike.date)}</span>{" "}
              {t("spikes.item", {
                events: formatNumber(spike.events),
                ratio: spike.ratio,
                expected: formatNumber(spike.expected),
                hour: hour(spike.peakHour),
                peak: formatNumber(spike.peakHourEvents),
              })}
            </span>
            {requested.includes(spike.date) ? (
              <span role="status" className="text-muted-foreground">
                {t("spikes.requested")}
              </span>
            ) : (
              <Button variant="outline" className="h-8 font-normal" onClick={() => setConfirming(spike)}>
                {t("spikes.delete")}
              </Button>
            )}
          </li>
        ))}
      </ul>
      {confirming && (
        <DeleteSpikeDialog
          siteId={siteId}
          environment={environment ?? DEFAULT_ENVIRONMENT}
          spike={confirming}
          onClose={() => setConfirming(null)}
          onRequested={(date) => {
            setRequested((dates) => [...dates, date]);
            setConfirming(null);
          }}
        />
      )}
    </section>
  );
}

/** Asks before requesting the deletion of an environment's events of a flagged day. */
function DeleteSpikeDialog({
  siteId,
  environment,
  spike,
  onClose,
  onRequested,
}: {
  siteId: string;
  environment: string;
  spike: TrafficSpike;
  onClose: () => void;
  onRequested: (date: string) => void;
}) {
  const [pending, startTransition] = useTransition();
  const [error, setError] = useState<MessageKey | null>(null);
  // One key per dialog: a double click or a retry requests the deletion once.
  const idempotencyKey = useRef<string | null>(null);

  function confirm() {
    idempotencyKey.current ??= crypto.randomUUID();
    const key = idempotencyKey.current;
    setError(null);
    startTransition(async () => {
      const result = await deleteSpikeDay(siteId, environment, spike.date, key);
      if (!result.ok) {
        if (!result.keepKey) idempotencyKey.current = null;
        setError(result.error);
        return;
      }
      onRequested(spike.date);
    });
  }

  return (
    <Dialog
      open
      onOpenChange={(next) => {
        if (!next && !pending) onClose();
      }}
    >
      <DialogContent className="gap-5 p-6 sm:max-w-md">
        <DialogHeader>
          <DialogTitle className="text-base font-medium">
            {t("spikes.deleteTitle", { date: formatLongDate(spike.date) })}
          </DialogTitle>
          <DialogDescription>
            {t("spikes.deleteText", {
              environment,
              date: formatLongDate(spike.date),
              events: formatNumber(spike.events),
            })}
          </DialogDescription>
        </DialogHeader>
        {error && (
          <p role="alert" className="text-[13px] text-destructive">
            {t(error)}
          </p>
        )}
        <DialogFooter className="-mx-6 -mb-6 px-6">
          <DialogClose disabled={pending} render={<Button variant="outline" className="h-9 font-normal" />}>
            {t("common.cancel")}
          </DialogClose>
          <Button onClick={confirm} disabled={pending} className="h-9 bg-red-700 font-normal text-white hover:bg-red-800">
            {pending ? t("spikes.deleting") : t("spikes.deleteConfirm")}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}
