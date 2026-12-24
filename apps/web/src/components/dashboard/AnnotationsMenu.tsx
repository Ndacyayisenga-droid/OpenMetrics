"use client";

import { useState, useTransition, type FormEvent } from "react";
import { Flag, Pencil, X } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Popover, PopoverContent, PopoverTrigger } from "@/components/ui/popover";
import { addAnnotation, changeAnnotation, deleteAnnotation, type AnnotationResult } from "@/lib/data/annotation-actions";
import type { ChartAnnotation } from "@/lib/data/types";
import { formatShortDate, t, type MessageKey } from "@/lib/messages";
import { useIdempotencyKey } from "@/lib/use-idempotency-key";
import { cn } from "@/lib/utils";

/** A site has at most this many annotations, a text this many characters, and a day this range (contracts/openapi.yaml). */
export const MAX_ANNOTATIONS = 500;
export const MAX_ANNOTATION_TEXT_LENGTH = 120;
const FIRST_DATE = "2000-01-01";
const LAST_DATE = "2099-12-31";

const validDate = (date: string) => /^\d{4}-\d{2}-\d{2}$/.test(date) && date >= FIRST_DATE && date <= LAST_DATE;

interface AnnotationsMenuProps {
  siteId: string;
  /** Every annotation of the site; the menu lists those from `from` to `to`. */
  annotations: readonly ChartAnnotation[];
  /** The chart's first and last local date. */
  from: string;
  to: string;
}

/** The annotations of the chart's range: add one, change or delete those the user may. */
export function AnnotationsMenu({ siteId, annotations, from, to }: AnnotationsMenuProps) {
  const [open, setOpen] = useState(false);
  const [date, setDate] = useState(to);
  const [text, setText] = useState("");
  const [editing, setEditing] = useState<{ id: string; date: string; text: string } | null>(null);
  const [message, setMessage] = useState<{ text: MessageKey; error: boolean } | null>(null);
  const [pending, startTransition] = useTransition();
  const adding = useIdempotencyKey();
  const changing = useIdempotencyKey();
  const deleting = useIdempotencyKey();
  const shown = annotations.filter((annotation) => annotation.date >= from && annotation.date <= to);

  function show(text: MessageKey, error = false) {
    setMessage({ text, error });
  }

  /** Checks the input in the browser; the backend checks it again. */
  function invalid(input: { date: string; text: string }): MessageKey | null {
    if (!validDate(input.date)) return "annotations.dateInvalid";
    if (!input.text.trim()) return "annotations.textInvalid";
    return null;
  }

  function write(
    key: ReturnType<typeof useIdempotencyKey>,
    action: () => Promise<AnnotationResult>,
    done: MessageKey,
    after: () => void,
  ) {
    startTransition(async () => {
      const result = await action();
      if (result.ok) {
        key.reset();
        after();
        show(done);
        return;
      }
      if (!result.keepKey) key.reset();
      show(result.error, true);
    });
  }

  function onAdd(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (pending) return;
    const input = { date, text: text.trim() };
    const problem = invalid(input);
    if (problem) return show(problem, true);
    const key = adding.keyFor({ siteId, ...input });
    write(adding, () => addAnnotation(siteId, input.date, input.text, key), "annotations.added", () => setText(""));
  }

  function onChange(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (pending || !editing) return;
    const input = { date: editing.date, text: editing.text.trim() };
    const problem = invalid(input);
    if (problem) return show(problem, true);
    const key = changing.keyFor({ siteId, id: editing.id, ...input });
    write(
      changing,
      () => changeAnnotation(siteId, editing.id, input.date, input.text, key),
      "annotations.changed",
      () => setEditing(null),
    );
  }

  function onDelete(annotation: ChartAnnotation) {
    if (pending) return;
    const key = deleting.keyFor({ siteId, id: annotation.id });
    write(deleting, () => deleteAnnotation(siteId, annotation.id, key), "annotations.deleted", () => setEditing(null));
  }

  return (
    <Popover
      open={open}
      onOpenChange={(next) => {
        setOpen(next);
        if (!next) {
          setMessage(null);
          setEditing(null);
        }
      }}
    >
      <PopoverTrigger
        render={
          <Button variant="outline" size="sm" className="h-7 text-[13px]">
            <Flag className="size-3.5" aria-hidden />
            {shown.length ? t("annotations.open", { count: shown.length }) : t("annotations.title")}
          </Button>
        }
      />
      <PopoverContent align="end" className="w-80">
        <div className="flex flex-col gap-3">
          <h2 className="text-sm font-medium">{t("annotations.title")}</h2>
          {shown.length ? (
            <ul className="-mx-1 flex max-h-64 flex-col gap-0.5 overflow-y-auto">
              {shown.map((annotation) =>
                editing?.id === annotation.id ? (
                  <li key={annotation.id} className="px-1 py-1">
                    <form onSubmit={onChange} className="flex flex-col gap-1.5" noValidate>
                      <AnnotationFields
                        idPrefix="annotation-edit"
                        date={editing.date}
                        text={editing.text}
                        onDate={(value) => setEditing({ ...editing, date: value })}
                        onText={(value) => setEditing({ ...editing, text: value })}
                      />
                      <div className="flex justify-end gap-2">
                        <Button type="button" variant="ghost" size="sm" onClick={() => setEditing(null)}>
                          {t("annotations.cancel")}
                        </Button>
                        <Button type="submit" size="sm" disabled={pending}>
                          {pending ? t("annotations.saving") : t("annotations.save")}
                        </Button>
                      </div>
                    </form>
                  </li>
                ) : (
                  <li key={annotation.id} className="flex items-start gap-1 rounded-md px-2 py-1.5 text-sm">
                    <span className="w-12 shrink-0 text-xs leading-5 text-muted-foreground tabular-nums">
                      {formatShortDate(annotation.date)}
                    </span>
                    <span className="min-w-0 flex-1 break-words">{annotation.text}</span>
                    {annotation.editable && (
                      <>
                        <Button
                          variant="ghost"
                          size="icon"
                          className="size-6 shrink-0 text-muted-foreground"
                          aria-label={t("annotations.edit", { text: annotation.text })}
                          disabled={pending}
                          onClick={() => {
                            setMessage(null);
                            setEditing({ id: annotation.id, date: annotation.date, text: annotation.text });
                          }}
                        >
                          <Pencil className="size-3" aria-hidden />
                        </Button>
                        <Button
                          variant="ghost"
                          size="icon"
                          className="size-6 shrink-0 text-muted-foreground hover:text-destructive"
                          aria-label={t("annotations.delete", { text: annotation.text })}
                          disabled={pending}
                          onClick={() => onDelete(annotation)}
                        >
                          <X className="size-3.5" aria-hidden />
                        </Button>
                      </>
                    )}
                  </li>
                ),
              )}
            </ul>
          ) : (
            <p className="text-xs text-muted-foreground">{t("annotations.empty")}</p>
          )}
          {annotations.length >= MAX_ANNOTATIONS ? (
            <p className="text-xs text-muted-foreground">{t("annotations.max", { max: MAX_ANNOTATIONS })}</p>
          ) : (
            <form onSubmit={onAdd} className="flex flex-col gap-1.5 border-t border-border pt-3" noValidate>
              <p className="text-xs font-medium">{t("annotations.addTitle")}</p>
              <AnnotationFields idPrefix="annotation-new" date={date} text={text} onDate={setDate} onText={setText} />
              <Button
                type="submit"
                size="sm"
                disabled={pending}
                className="self-end bg-violet-600 text-white hover:bg-violet-700"
              >
                {pending ? t("annotations.adding") : t("annotations.add")}
              </Button>
            </form>
          )}
          <p
            role={message?.error ? "alert" : "status"}
            className={cn("text-xs", message?.error ? "text-destructive" : "text-muted-foreground", !message && "sr-only")}
          >
            {message ? t(message.text, { max: MAX_ANNOTATIONS, maxText: MAX_ANNOTATION_TEXT_LENGTH }) : ""}
          </p>
        </div>
      </PopoverContent>
    </Popover>
  );
}

function AnnotationFields({
  idPrefix,
  date,
  text,
  onDate,
  onText,
}: {
  idPrefix: string;
  date: string;
  text: string;
  onDate: (value: string) => void;
  onText: (value: string) => void;
}) {
  return (
    <div className="grid grid-cols-[auto_1fr] items-center gap-x-2 gap-y-1.5">
      <Label htmlFor={`${idPrefix}-date`} className="text-xs font-normal">
        {t("annotations.date")}
      </Label>
      <Input
        id={`${idPrefix}-date`}
        type="date"
        min={FIRST_DATE}
        max={LAST_DATE}
        value={date}
        onChange={(event) => onDate(event.target.value)}
      />
      <Label htmlFor={`${idPrefix}-text`} className="text-xs font-normal">
        {t("annotations.text")}
      </Label>
      <Input
        id={`${idPrefix}-text`}
        value={text}
        maxLength={MAX_ANNOTATION_TEXT_LENGTH}
        autoComplete="off"
        onChange={(event) => onText(event.target.value)}
      />
    </div>
  );
}
