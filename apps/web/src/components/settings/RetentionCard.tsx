"use client";

import { useState, useTransition, type FormEvent } from "react";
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
} from "@/components/ui/dialog";
import { Label } from "@/components/ui/label";
import { selectClass } from "@/components/websites/fields";
import { updateRetention, type RetentionMonths } from "@/lib/data/site-settings-actions";
import { t, type MessageKey } from "@/lib/messages";
import { useIdempotencyKey } from "@/lib/use-idempotency-key";
import { DocsLink } from "@/components/common/DocsLink";
import { DOCS } from "@/lib/docs";

const PERIODS: readonly RetentionMonths[] = [1, 3, 6, 12, 24];
const DEFAULT: RetentionMonths = 24;

const period = (months: number) => (months === 1 ? t("retention.monthsOne") : t("retention.months", { months }));

/**
 * How many months of the website's data are kept (docs/ARCHITECTURE.md section 9.1). Lowering the period deletes
 * data, so it asks first; raising it saves at once.
 */
export function RetentionCard({
  siteId,
  months,
  readOnly = false,
}: {
  siteId: string;
  months: RetentionMonths;
  readOnly?: boolean;
}) {
  const [saved, setSaved] = useState(months);
  const [chosen, setChosen] = useState(months);
  const [confirming, setConfirming] = useState(false);
  const [status, setStatus] = useState<{ ok: boolean; message: MessageKey } | null>(null);
  const [pending, startTransition] = useTransition();
  const idempotency = useIdempotencyKey();

  function save() {
    const key = idempotency.keyFor({ siteId, months: chosen });
    setStatus(null);
    startTransition(async () => {
      const result = await updateRetention(siteId, chosen, key);
      setConfirming(false);
      if (result.ok) {
        idempotency.reset();
        setSaved(chosen);
        setStatus({ ok: true, message: "retention.saved" });
        return;
      }
      if (!result.keepKey) idempotency.reset();
      setStatus({ ok: false, message: result.error ?? "retention.saveFailed" });
    });
  }

  function onSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (pending || readOnly || chosen === saved) return;
    if (chosen < saved) setConfirming(true);
    else save();
  }

  return (
    <Panel title={t("retention.title")}>
      <form onSubmit={onSubmit} className="flex flex-col gap-3 text-[13px]">
        <p className="text-muted-foreground">
          {t("retention.text")}{" "}
          <DocsLink path={DOCS.retention} className="text-link underline underline-offset-2">
            {t("retention.docs")}
          </DocsLink>
        </p>
        <Label htmlFor="retention-months" className="font-normal">
          {t("retention.label")}
        </Label>
        <select
          id="retention-months"
          value={chosen}
          disabled={readOnly || pending}
          onChange={(e) => {
            setChosen(Number(e.target.value) as RetentionMonths);
            setStatus(null);
          }}
          aria-describedby={chosen > saved ? "retention-raise" : undefined}
          className={selectClass}
        >
          {PERIODS.map((months) => (
            <option key={months} value={months}>
              {months === DEFAULT ? t("retention.default", { months }) : period(months)}
            </option>
          ))}
        </select>
        {chosen > saved && (
          <p id="retention-raise" className="text-muted-foreground">
            {t("retention.raiseHint")}
          </p>
        )}
        {!readOnly && (
          <div className="flex flex-wrap items-center gap-3">
            <Button
              type="submit"
              disabled={pending || chosen === saved}
              className="h-9 bg-violet-600 font-normal text-white hover:bg-violet-700"
            >
              {pending ? t("siteSettings.saving") : t("retention.save")}
            </Button>
          </div>
        )}
        <p role="status" className={status?.ok === false ? "text-destructive" : "text-emerald-700"}>
          {status ? t(status.message) : ""}
        </p>
      </form>
      <Dialog
        open={confirming}
        onOpenChange={(open) => {
          if (pending && !open) return;
          setConfirming(open);
        }}
      >
        <DialogContent className="gap-5 p-6 sm:max-w-md">
          <DialogHeader>
            <DialogTitle className="text-base font-medium">{t("retention.lowerTitle", { months: period(chosen) })}</DialogTitle>
            <DialogDescription>{t("retention.lowerText", { months: period(chosen) })}</DialogDescription>
          </DialogHeader>
          <DialogFooter className="-mx-6 -mb-6 px-6">
            <DialogClose disabled={pending} render={<Button variant="outline" className="h-9 font-normal" />}>
              {t("common.cancel")}
            </DialogClose>
            <Button onClick={save} disabled={pending} className="h-9 bg-red-700 font-normal text-white hover:bg-red-800">
              {pending ? t("siteSettings.saving") : t("retention.lowerConfirm")}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </Panel>
  );
}
