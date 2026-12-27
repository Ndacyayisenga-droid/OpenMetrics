"use client";

import { useState, useTransition } from "react";
import { Panel } from "@/components/common/Panel";
import { Switch } from "@/components/ui/switch";
import { updateRespectDnt } from "@/lib/data/exclusion-actions";
import { t, type MessageKey } from "@/lib/messages";
import { useIdempotencyKey } from "@/lib/use-idempotency-key";

/**
 * Whether the website honours the browser signals Do-Not-Track and Global Privacy Control (feature T11). The switch
 * saves at once; it shows the stored setting, so a failed save leaves it as it was.
 */
export function DntCard({ siteId, respectDnt, readOnly = false }: { siteId: string; respectDnt: boolean; readOnly?: boolean }) {
  const [saved, setSaved] = useState(respectDnt);
  const [status, setStatus] = useState<{ ok: boolean; message: MessageKey } | null>(null);
  const [pending, startTransition] = useTransition();
  const idempotency = useIdempotencyKey();

  function onChange(checked: boolean) {
    if (pending) return;
    setStatus(null);
    const key = idempotency.keyFor({ siteId, respectDnt: checked });
    startTransition(async () => {
      const result = await updateRespectDnt(siteId, checked, key);
      if (result.ok) {
        idempotency.reset();
        setSaved(result.respectDnt);
        setStatus({ ok: true, message: result.respectDnt ? "dnt.on" : "dnt.off" });
        return;
      }
      if (!result.keepKey) idempotency.reset();
      setStatus({ ok: false, message: result.error });
    });
  }

  return (
    <Panel title={t("dnt.title")}>
      <div className="flex flex-col gap-3 text-[13px]">
        <div className="flex items-center justify-between gap-4">
          <label htmlFor="respect-dnt" className="text-sm">
            {t("dnt.label")}
          </label>
          <Switch id="respect-dnt" checked={saved} disabled={pending || readOnly} onCheckedChange={onChange} aria-describedby="respect-dnt-text" />
        </div>
        <p id="respect-dnt-text" className="text-muted-foreground">
          {t("dnt.text")}
        </p>
        <p role="status" className={status?.ok === false ? "text-destructive" : "text-emerald-700"}>
          {status ? t(status.message) : ""}
        </p>
      </div>
    </Panel>
  );
}
