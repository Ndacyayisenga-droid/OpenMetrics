"use client";

import { useState, useTransition } from "react";
import { RefreshCw } from "lucide-react";
import type { Schemas } from "@openmetrics/api-client";
import { CopyButton } from "@/components/common/CopyButton";
import { Panel } from "@/components/common/Panel";
import { Button } from "@/components/ui/button";
import {
  Dialog,
  DialogClose,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
  DialogTrigger,
} from "@/components/ui/dialog";
import { rotateTrackingKey } from "@/lib/data/site-settings-actions";
import { formatDateTime, formatLongDate, t, type MessageKey } from "@/lib/messages";
import { useIdempotencyKey } from "@/lib/use-idempotency-key";
import { cn } from "@/lib/utils";

/** Hours the previous key keeps working by default (contract, `previous_key_grace_hours`). */
const GRACE_HOURS = 24;

type Grace = "keep" | "stop";

function RotateDialog({ siteId, environment }: { siteId: string; environment: string }) {
  const [open, setOpen] = useState(false);
  const [grace, setGrace] = useState<Grace>("keep");
  const [error, setError] = useState<MessageKey | null>(null);
  const [pending, startTransition] = useTransition();
  const idempotency = useIdempotencyKey();

  function confirm() {
    const hours = grace === "keep" ? GRACE_HOURS : 0;
    const key = idempotency.keyFor({ siteId, environment, hours });
    setError(null);
    startTransition(async () => {
      const result = await rotateTrackingKey(siteId, environment, hours, key);
      if (!result.ok) {
        if (!result.keepKey) idempotency.reset();
        setError(result.error ?? "siteSettings.rotateFailed");
        return;
      }
      idempotency.reset();
      setOpen(false);
    });
  }

  const option = (value: Grace, label: MessageKey, hint: MessageKey) => (
    <label
      className={cn(
        "flex cursor-pointer gap-3 rounded-lg border p-3 text-sm",
        grace === value ? "border-violet-400 bg-violet-50/60" : "border-border",
      )}
    >
      <input
        type="radio"
        name="grace"
        value={value}
        checked={grace === value}
        onChange={() => setGrace(value)}
        className="mt-0.5 accent-violet-600"
      />
      <span>
        <span className="block">{t(label)}</span>
        <span className="block text-[13px] text-muted-foreground">{t(hint)}</span>
      </span>
    </label>
  );

  return (
    <Dialog
      open={open}
      onOpenChange={(next) => {
        if (pending && !next) return;
        setOpen(next);
        if (!next) {
          setError(null);
          setGrace("keep");
          idempotency.reset();
        }
      }}
    >
      <DialogTrigger render={<Button variant="outline" className="h-9 font-normal" />}>
        <RefreshCw className="size-4" aria-hidden />
        {t("siteSettings.rotate")}
      </DialogTrigger>
      <DialogContent className="gap-5 p-6 sm:max-w-md">
        <DialogHeader>
          <DialogTitle className="text-base font-medium">{t("siteSettings.rotateTitle")}</DialogTitle>
          <DialogDescription>{t("siteSettings.rotateText")}</DialogDescription>
        </DialogHeader>
        <fieldset className="flex flex-col gap-2.5">
          <legend className="sr-only">{t("siteSettings.rotateTitle")}</legend>
          {option("keep", "siteSettings.rotateGrace", "siteSettings.rotateGraceHint")}
          {option("stop", "siteSettings.rotateNow", "siteSettings.rotateNowHint")}
        </fieldset>
        {error && (
          <p role="alert" className="text-[13px] text-destructive">
            {t(error)}
          </p>
        )}
        <DialogFooter className="-mx-6 -mb-6 px-6">
          <DialogClose disabled={pending} render={<Button variant="outline" className="h-9 font-normal" />}>
            {t("common.cancel")}
          </DialogClose>
          <Button onClick={confirm} disabled={pending} className="h-9 bg-violet-600 font-normal text-white hover:bg-violet-700">
            {pending ? t("siteSettings.rotating") : t("siteSettings.rotateConfirm")}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}

/** The site's tracking keys, one per environment (Phase 1: production only), with copy and rotate. */
export function TrackingKeyCard({ siteId, trackingKeys }: { siteId: string; trackingKeys: readonly Schemas["TrackingKey"][] }) {
  return (
    <Panel title={t("siteSettings.trackingKey")}>
      <p className="-mt-2 mb-4 text-[13px] text-muted-foreground">{t("siteSettings.trackingKeyText")}</p>
      <ul className="flex flex-col gap-5">
        {trackingKeys.map((trackingKey) => (
          <li key={trackingKey.environment} className="flex flex-col gap-3">
            <p className="text-[13px] text-muted-foreground">
              {t("siteSettings.environment", { name: trackingKey.environment })} ·{" "}
              {t("siteSettings.createdOn", { date: formatLongDate(trackingKey.created_at) })}
            </p>
            <div className="flex items-center gap-2 rounded-lg bg-muted/60 px-3 py-2">
              <code className="min-w-0 flex-1 truncate font-mono text-sm">{trackingKey.key}</code>
              <CopyButton text={trackingKey.key} />
            </div>
            {trackingKey.previous_key && (
              <p className="text-[13px] text-muted-foreground">
                {t("siteSettings.previousKey", {
                  key: trackingKey.previous_key.key,
                  date: formatDateTime(trackingKey.previous_key.expires_at),
                })}
              </p>
            )}
            <div>
              <RotateDialog siteId={siteId} environment={trackingKey.environment} />
            </div>
          </li>
        ))}
      </ul>
    </Panel>
  );
}
