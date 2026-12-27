"use client";

import { useState, useTransition, type FormEvent } from "react";
import { Panel } from "@/components/common/Panel";
import { Button } from "@/components/ui/button";
import { Label } from "@/components/ui/label";
import { updateExclusions, type ExclusionsUpdate } from "@/lib/data/exclusion-actions";
import { t, type MessageKey } from "@/lib/messages";
import { useIdempotencyKey } from "@/lib/use-idempotency-key";
import { cn } from "@/lib/utils";

/** The most entries of each list (contract, `SitePrivacy`). */
const MAX_ENTRIES = 50;

const textareaClass =
  "min-h-24 w-full resize-y rounded-lg border border-input bg-transparent px-2.5 py-2 font-mono text-[12.5px] leading-relaxed focus-visible:border-ring focus-visible:ring-3 focus-visible:ring-ring/50 focus-visible:outline-none aria-invalid:border-destructive aria-invalid:ring-3 aria-invalid:ring-destructive/20";

type List = "paths" | "ranges";

/** The non-empty lines of a text field with their line numbers (from 1). */
function entries(text: string): { line: number; value: string }[] {
  return text
    .split("\n")
    .map((value, index) => ({ line: index + 1, value: value.trim() }))
    .filter(({ value }) => value.length > 0);
}

/** The values of a list as the API takes them: without empty lines. */
const values = (text: string): string[] => entries(text).map(({ value }) => value);

const same = (a: string[], b: string[]) => a.length === b.length && a.every((value, index) => value === b[index]);

/**
 * The website's excluded page paths and IP ranges (feature T10): one entry per line. Only changed lists are sent; the
 * stored lists come back normalized (duplicates dropped, ranges in canonical notation) and replace the text.
 */
export function ExclusionsCard({
  siteId,
  paths: savedPaths,
  ranges: savedRanges,
  readOnly = false,
}: {
  siteId: string;
  paths: string[];
  ranges: string[];
  /** For members who may not change the site: the lists are shown, not editable. */
  readOnly?: boolean;
}) {
  const [saved, setSaved] = useState({ paths: savedPaths, ranges: savedRanges });
  const [text, setText] = useState({ paths: savedPaths.join("\n"), ranges: savedRanges.join("\n") });
  const [errors, setErrors] = useState<Partial<Record<List, MessageKey | { lines: number[] }>>>({});
  const [formError, setFormError] = useState<MessageKey | null>(null);
  const [done, setDone] = useState(false);
  const [pending, startTransition] = useTransition();
  const idempotency = useIdempotencyKey();

  const update: ExclusionsUpdate = {};
  if (!same(values(text.paths), saved.paths)) update.excluded_paths = values(text.paths);
  if (!same(values(text.ranges), saved.ranges)) update.excluded_ip_ranges = values(text.ranges);
  const changed = Object.keys(update).length > 0;

  function edit(list: List, value: string) {
    setText((current) => ({ ...current, [list]: value }));
    setErrors((current) => ({ ...current, [list]: undefined }));
    setDone(false);
  }

  /** Checks what can be checked here: the number of entries, and that paths start with /. */
  function checked(): boolean {
    const found: Partial<Record<List, MessageKey | { lines: number[] }>> = {};
    for (const list of ["paths", "ranges"] as const) {
      if (entries(text[list]).length > MAX_ENTRIES) found[list] = "exclusions.tooMany";
    }
    const badPaths = entries(text.paths).filter(({ value }) => !value.startsWith("/"));
    if (!found.paths && badPaths.length > 0) found.paths = { lines: badPaths.map(({ line }) => line) };
    setErrors(found);
    return Object.keys(found).length === 0;
  }

  function onSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (pending || !changed || readOnly) return;
    setDone(false);
    setFormError(null);
    if (!checked()) return;
    const key = idempotency.keyFor({ siteId, update });
    const lines = { paths: entries(text.paths), ranges: entries(text.ranges) };
    startTransition(async () => {
      const result = await updateExclusions(siteId, update, key);
      if (result.ok) {
        idempotency.reset();
        setSaved({ paths: result.paths, ranges: result.ranges });
        setText({ paths: result.paths.join("\n"), ranges: result.ranges.join("\n") });
        setDone(true);
        return;
      }
      if (!result.keepKey) idempotency.reset();
      const found: Partial<Record<List, { lines: number[] }>> = {};
      for (const list of ["paths", "ranges"] as const) {
        const bad = result.invalid[list].map((index) => lines[list][index]?.line).filter((line) => line !== undefined);
        if (bad.length > 0) found[list] = { lines: bad };
      }
      setErrors(found);
      setFormError(result.error ?? null);
    });
  }

  function errorText(list: List): string | null {
    const error = errors[list];
    if (!error) return null;
    if (typeof error === "string") return t(error);
    return t(list === "paths" ? "exclusions.invalidPaths" : "exclusions.invalidRanges", { lines: error.lines.join(", ") });
  }

  return (
    <Panel title={t("exclusions.title")}>
      <form onSubmit={onSubmit} className="flex flex-col gap-4" noValidate>
        <p className="text-[13px] text-muted-foreground">{t("exclusions.text")}</p>
        {(["paths", "ranges"] as const).map((list) => (
          <div key={list} className="flex flex-col gap-2">
            <Label htmlFor={`exclusions-${list}`} className="font-normal">
              {t(list === "paths" ? "exclusions.paths" : "exclusions.ranges")}
            </Label>
            <textarea
              id={`exclusions-${list}`}
              value={text[list]}
              onChange={(e) => edit(list, e.target.value)}
              readOnly={readOnly}
              placeholder={list === "paths" ? "/admin/**" : "203.0.113.0/24"}
              spellCheck={false}
              autoCapitalize="off"
              autoCorrect="off"
              rows={3}
              aria-invalid={errors[list] ? true : undefined}
              aria-describedby={[`exclusions-${list}-hint`, errors[list] && `exclusions-${list}-error`].filter(Boolean).join(" ")}
              className={textareaClass}
            />
            <p id={`exclusions-${list}-hint`} className="text-[13px] text-muted-foreground">
              {t(list === "paths" ? "exclusions.pathsHint" : "exclusions.rangesHint")}
            </p>
            {errors[list] && (
              <p id={`exclusions-${list}-error`} className="text-[13px] text-destructive">
                {errorText(list)}
              </p>
            )}
          </div>
        ))}
        {!readOnly && (
          <div className="flex flex-wrap items-center gap-3">
            <Button type="submit" disabled={pending || !changed} className="h-9 bg-violet-600 font-normal text-white hover:bg-violet-700">
              {pending ? t("siteSettings.saving") : t("exclusions.save")}
            </Button>
            <p role="status" className="text-[13px] text-emerald-700">
              {done ? t("exclusions.saved") : ""}
            </p>
          </div>
        )}
        <p role="alert" className={cn("text-[13px] text-destructive", !formError && "sr-only")}>
          {formError ? t(formError) : ""}
        </p>
      </form>
    </Panel>
  );
}
