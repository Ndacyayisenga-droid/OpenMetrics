"use client";

import { useState, type FormEvent } from "react";
import { useQueryStates } from "nuqs";
import { CalendarDays, ChevronDown } from "lucide-react";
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
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuRadioGroup,
  DropdownMenuRadioItem,
  DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { formatShortDate, t, type MessageKey } from "@/lib/messages";
import { isIsoDate, RANGE_PRESETS, rangeParsers, toRangeQuery, type RangePreset } from "@/lib/search-params";
import { usePageTransition } from "@/components/layout/PageTransition";

/** Today in the browser's timezone, YYYY-MM-DD; the API checks the end date against the site's own today. */
function localToday(): string {
  const now = new Date();
  return `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, "0")}-${String(now.getDate()).padStart(2, "0")}`;
}

/**
 * The date range of the stats pages, in the URL (`?range=`, and `?from=` and `?to=` for a custom range). A preset
 * applies at once; "Custom range…" asks for both dates in a dialog first.
 */
export function RangePicker({ className }: { className?: string }) {
  const [params, setParams] = useQueryStates(rangeParsers);
  const startTransition = usePageTransition();
  const query = toRangeQuery(params);
  const label =
    query.range === "custom"
      ? `${formatShortDate(query.from)} – ${formatShortDate(query.to)}`
      : t(`topbar.range.${query.range}` satisfies MessageKey);
  const [open, setOpen] = useState(false);

  const choose = (value: RangePreset) => {
    if (value === "custom") setOpen(true);
    else void setParams({ range: value, from: null, to: null }, { startTransition });
  };

  return (
    <>
      <DropdownMenu>
        <DropdownMenuTrigger render={<Button variant="outline" className={className} />}>
          <CalendarDays className="size-4 text-muted-foreground" aria-hidden />
          {/* The name keeps the visible range (WCAG 2.5.3); below sm only the icon is visible. */}
          <span className="sr-only">{t("topbar.range")}: </span>
          <span className="sr-only sm:not-sr-only">{label}</span>
          <ChevronDown className="size-3.5 text-muted-foreground" aria-hidden />
        </DropdownMenuTrigger>
        <DropdownMenuContent align="end" className="w-44">
          <DropdownMenuRadioGroup value={query.range} onValueChange={(value: RangePreset) => choose(value)}>
            {RANGE_PRESETS.map((preset) => (
              <DropdownMenuRadioItem key={preset} value={preset} closeOnClick>
                {t(`topbar.range.${preset}` satisfies MessageKey)}
              </DropdownMenuRadioItem>
            ))}
          </DropdownMenuRadioGroup>
        </DropdownMenuContent>
      </DropdownMenu>
      <CustomRangeDialog
        id="range"
        title={t("topbar.custom.title")}
        text={t("topbar.custom.text")}
        open={open}
        onOpenChange={setOpen}
        initial={query.range === "custom" ? query : undefined}
        onApply={(from, to) => {
          setOpen(false);
          void setParams({ range: "custom", from, to }, { startTransition });
        }}
      />
    </>
  );
}

/**
 * Asks for the first and the last date of a period, neither after today. `id` prefixes the element ids, so the
 * dialogs of the range and of the comparison stay apart.
 */
export function CustomRangeDialog({
  id,
  title,
  text,
  open,
  onOpenChange,
  initial,
  onApply,
}: {
  id: string;
  title: string;
  text: string;
  open: boolean;
  onOpenChange: (open: boolean) => void;
  initial?: { from: string; to: string };
  onApply: (from: string, to: string) => void;
}) {
  const [error, setError] = useState<MessageKey | null>(null);
  const today = localToday();

  function onSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    const from = String(form.get("from") ?? "");
    const to = String(form.get("to") ?? "");
    if (!isIsoDate(from) || !isIsoDate(to)) return setError("topbar.custom.errorMissing");
    if (to > today) return setError("topbar.custom.errorFuture");
    if (from > to) return setError("topbar.custom.errorOrder");
    setError(null);
    onApply(from, to);
  }

  return (
    <Dialog
      open={open}
      onOpenChange={(next: boolean) => {
        if (!next) setError(null);
        onOpenChange(next);
      }}
    >
      <DialogContent className="gap-5 p-6 sm:max-w-sm">
        <DialogHeader>
          <DialogTitle className="text-base font-medium">{title}</DialogTitle>
          <DialogDescription>{text}</DialogDescription>
        </DialogHeader>
        <form id={`custom-${id}`} onSubmit={onSubmit} className="grid grid-cols-2 gap-4">
          <div className="flex flex-col gap-2">
            <Label htmlFor={`${id}-from`} className="font-normal">{t("topbar.custom.from")}</Label>
            <Input
              id={`${id}-from`}
              name="from"
              type="date"
              required
              max={today}
              defaultValue={initial?.from}
              aria-invalid={error === "topbar.custom.errorOrder" ? true : undefined}
              aria-describedby={error ? `${id}-error` : undefined}
            />
          </div>
          <div className="flex flex-col gap-2">
            <Label htmlFor={`${id}-to`} className="font-normal">{t("topbar.custom.to")}</Label>
            <Input
              id={`${id}-to`}
              name="to"
              type="date"
              required
              max={today}
              defaultValue={initial?.to ?? today}
              aria-invalid={error ? true : undefined}
              aria-describedby={error ? `${id}-error` : undefined}
            />
          </div>
          <p id={`${id}-error`} role="alert" className="col-span-2 text-[13px] text-destructive empty:hidden">
            {error ? t(error) : ""}
          </p>
        </form>
        <DialogFooter className="-mx-6 -mb-6 px-6">
          <DialogClose render={<Button variant="outline" className="h-9 font-normal" />}>
            {t("common.cancel")}
          </DialogClose>
          <Button
            type="submit"
            form={`custom-${id}`}
            className="h-9 bg-violet-600 font-normal text-white hover:bg-violet-700"
          >
            {t("topbar.custom.apply")}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}
