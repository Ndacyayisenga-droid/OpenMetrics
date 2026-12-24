"use client";

import { useState, useTransition, type FormEvent } from "react";
import { Bookmark, Check, X } from "lucide-react";
import { useFilters } from "@/components/filters/use-filters";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Popover, PopoverContent, PopoverTrigger } from "@/components/ui/popover";
import { deleteSegment, saveSegment } from "@/lib/data/segment-actions";
import type { SavedSegment } from "@/lib/data/types";
import { t, type MessageKey } from "@/lib/messages";
import { useIdempotencyKey } from "@/lib/use-idempotency-key";
import { cn } from "@/lib/utils";

/** A site has at most this many segments, and a name this many characters (contracts/openapi.yaml). */
export const MAX_SEGMENTS = 50;
export const MAX_SEGMENT_NAME_LENGTH = 60;

const sameFilters = (a: readonly string[], b: readonly string[]) =>
  a.length === b.length && a.every((text) => b.includes(text));

/** The site's saved segments: apply one, delete one, or save the current filters as a new one. */
export function SegmentsMenu({ siteId, segments }: { siteId: string; segments: readonly SavedSegment[] }) {
  const { texts, replace } = useFilters();
  const [open, setOpen] = useState(false);
  const [name, setName] = useState("");
  const [message, setMessage] = useState<{ text: MessageKey; error: boolean } | null>(null);
  const [pending, startTransition] = useTransition();
  const saving = useIdempotencyKey();
  const deleting = useIdempotencyKey();

  function show(text: MessageKey, error = false) {
    setMessage({ text, error });
  }

  function apply(segment: SavedSegment) {
    replace(segment.filters);
    setMessage(null);
    setOpen(false);
  }

  function onSave(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (pending) return;
    const trimmed = name.trim();
    if (!trimmed) {
      show("segments.nameInvalid", true);
      return;
    }
    const input = { siteId, name: trimmed, filters: texts };
    const key = saving.keyFor(input);
    startTransition(async () => {
      const result = await saveSegment(siteId, trimmed, texts, key);
      if (result.ok) {
        saving.reset();
        setName("");
        show("segments.saved");
        return;
      }
      if (!result.keepKey) saving.reset();
      show(result.error, true);
    });
  }

  function onDelete(segment: SavedSegment) {
    if (pending) return;
    const key = deleting.keyFor({ siteId, id: segment.id });
    startTransition(async () => {
      const result = await deleteSegment(siteId, segment.id, key);
      if (result.ok) {
        deleting.reset();
        show("segments.deleted");
        return;
      }
      if (!result.keepKey) deleting.reset();
      show(result.error, true);
    });
  }

  return (
    <Popover
      open={open}
      onOpenChange={(next) => {
        setOpen(next);
        if (!next) setMessage(null);
      }}
    >
      <PopoverTrigger
        render={
          <Button variant="outline" size="sm">
            <Bookmark className="size-3.5" aria-hidden />
            {segments.length ? t("segments.open", { count: segments.length }) : t("segments.title")}
          </Button>
        }
      />
      <PopoverContent align="start" className="w-80">
        <div className="flex flex-col gap-3">
          <h2 className="text-sm font-medium">{t("segments.title")}</h2>
          {segments.length ? (
            <ul className="-mx-1 flex max-h-64 flex-col overflow-y-auto">
              {segments.map((segment) => {
                const active = sameFilters(segment.filters, texts);
                return (
                  <li key={segment.id} className="flex items-center gap-1">
                    {/* The button's name is the segment's; pressed says it is applied. */}
                    <button
                      type="button"
                      onClick={() => apply(segment)}
                      title={t("segments.apply", { name: segment.name })}
                      aria-pressed={active}
                      className="flex min-w-0 flex-1 items-center gap-2 rounded-md px-2 py-1.5 text-left text-sm outline-none hover:bg-muted focus-visible:ring-3 focus-visible:ring-ring/50"
                    >
                      <Check className={cn("size-3.5 shrink-0 text-violet-600", !active && "invisible")} aria-hidden />
                      <span className="truncate">{segment.name}</span>
                    </button>
                    <span className="shrink-0 px-1 text-xs text-muted-foreground">
                      {segment.filters.length === 1
                        ? t("segments.filterCountOne")
                        : t("segments.filterCount", { count: segment.filters.length })}
                    </span>
                    {segment.deletable && (
                      <Button
                        variant="ghost"
                        size="icon"
                        className="size-7 shrink-0 text-muted-foreground hover:text-destructive"
                        aria-label={t("segments.delete", { name: segment.name })}
                        disabled={pending}
                        onClick={() => onDelete(segment)}
                      >
                        <X className="size-3.5" aria-hidden />
                      </Button>
                    )}
                  </li>
                );
              })}
            </ul>
          ) : (
            <p className="text-xs text-muted-foreground">{t("segments.empty")}</p>
          )}
          {texts.length > 0 &&
            (segments.length >= MAX_SEGMENTS ? (
              <p className="text-xs text-muted-foreground">{t("segments.max", { max: MAX_SEGMENTS })}</p>
            ) : (
              <form onSubmit={onSave} className="flex flex-col gap-1.5 border-t border-border pt-3" noValidate>
                <Label htmlFor="segment-name">{t("segments.name")}</Label>
                <p className="text-xs text-muted-foreground">{t("segments.saveTitle")}</p>
                <div className="flex gap-2">
                  <Input
                    id="segment-name"
                    value={name}
                    maxLength={MAX_SEGMENT_NAME_LENGTH}
                    autoComplete="off"
                    onChange={(event) => setName(event.target.value)}
                  />
                  <Button
                    type="submit"
                    size="sm"
                    disabled={pending}
                    className="h-8 shrink-0 bg-violet-600 text-white hover:bg-violet-700"
                  >
                    {pending ? t("segments.saving") : t("segments.save")}
                  </Button>
                </div>
              </form>
            ))}
          <p
            role={message?.error ? "alert" : "status"}
            className={cn("text-xs", message?.error ? "text-destructive" : "text-muted-foreground", !message && "sr-only")}
          >
            {message ? t(message.text, { maxSegments: MAX_SEGMENTS, maxName: MAX_SEGMENT_NAME_LENGTH }) : ""}
          </p>
        </div>
      </PopoverContent>
    </Popover>
  );
}
