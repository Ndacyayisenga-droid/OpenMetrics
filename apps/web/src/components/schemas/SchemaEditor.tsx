"use client";

import { useState, useTransition, type FormEvent } from "react";
import { useRouter } from "next/navigation";
import Link from "next/link";
import { Plus, Trash2, TriangleAlert } from "lucide-react";
import { Panel } from "@/components/common/Panel";
import { schemaHref } from "@/components/schemas/links";
import { Button, buttonVariants } from "@/components/ui/button";
import { cn } from "@/lib/utils";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { Switch } from "@/components/ui/switch";
import { saveSchema } from "@/lib/data/schema-actions";
import type { PropertyType } from "@/lib/data/types";
import { t, type MessageKey } from "@/lib/messages";
import {
  checkDraft,
  emptyProperty,
  MAX_PROPERTIES,
  PROPERTY_TYPES,
  type DraftProblem,
  type PropertyDraft,
  type SchemaDraft,
} from "@/lib/schema-draft";
import { useIdempotencyKey } from "@/lib/use-idempotency-key";

const primaryBtn = "h-9 bg-violet-600 px-3 font-normal text-white hover:bg-violet-700";

interface SchemaEditorProps {
  siteId: string;
  /** The event name of the schema being changed, or null to create one. */
  existing: string | null;
  initial: SchemaDraft;
  /** A note above the form, such as where the suggestion came from. */
  notes?: string[];
}

/** Creates an event schema, or adds a version to one: event name, description and the properties. */
export function SchemaEditor({ siteId, existing, initial, notes = [] }: SchemaEditorProps) {
  const router = useRouter();
  const [draft, setDraft] = useState<SchemaDraft>(initial);
  const [problem, setProblem] = useState<DraftProblem | null>(null);
  const [error, setError] = useState<MessageKey | null>(null);
  const [pending, startTransition] = useTransition();
  const saving = useIdempotencyKey();

  const setProperty = (index: number, change: Partial<PropertyDraft>) =>
    setDraft((current) => ({
      ...current,
      properties: current.properties.map((property, i) => (i === index ? { ...property, ...change } : property)),
    }));

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (pending) return;
    const found = checkDraft(draft);
    setProblem(found);
    setError(null);
    if (found) return;
    const key = saving.keyFor({ siteId, existing, draft });
    startTransition(async () => {
      const result = await saveSchema(siteId, existing, draft, key);
      if (result.ok) {
        saving.reset();
        router.push(schemaHref(`/schemas/${encodeURIComponent(result.eventName)}`, siteId));
        return;
      }
      if (!result.keepKey) saving.reset();
      setError(result.error);
    });
  }

  const invalid = (field: DraftProblem["field"]) => (problem?.field === field ? true : undefined);
  const problemId = "schema-problem";

  return (
    <form onSubmit={submit} noValidate className="flex flex-col gap-5">
      {notes.map((note) => (
        <p key={note} className="text-[13px] text-muted-foreground">
          {note}
        </p>
      ))}
      <Panel title={t("schemas.editor.eventName")}>
        <div className="grid gap-4 md:grid-cols-2">
          <div className="flex flex-col gap-2">
            <Label htmlFor="schema-event-name" className="font-normal">
              {t("schemas.editor.eventName")}
            </Label>
            <Input
              id="schema-event-name"
              value={draft.eventName}
              onChange={(e) => setDraft({ ...draft, eventName: e.target.value })}
              readOnly={existing !== null}
              aria-invalid={invalid("eventName")}
              aria-describedby={invalid("eventName") ? problemId : undefined}
              className="h-9 font-mono"
              maxLength={140}
            />
          </div>
          <div className="flex flex-col gap-2">
            <Label htmlFor="schema-description" className="font-normal">
              {t("schemas.editor.description")}
            </Label>
            <Input
              id="schema-description"
              value={draft.description}
              onChange={(e) => setDraft({ ...draft, description: e.target.value })}
              placeholder={t("schemas.editor.descriptionHint")}
              aria-invalid={invalid("description")}
              aria-describedby={invalid("description") ? problemId : undefined}
              className="h-9"
              maxLength={520}
            />
          </div>
        </div>
      </Panel>

      <Panel
        title={t("schemas.editor.properties")}
        action={
          <span className="text-[13px] text-muted-foreground">
            {draft.properties.length} / {MAX_PROPERTIES}
          </span>
        }
      >
        <div className="flex flex-col gap-3">
          {draft.properties.map((property, index) => (
            <PropertyRow
              key={index}
              index={index}
              property={property}
              invalid={problem?.field === index}
              problemId={problemId}
              onChange={(change) => setProperty(index, change)}
              onRemove={() =>
                setDraft((current) => ({ ...current, properties: current.properties.filter((_, i) => i !== index) }))
              }
            />
          ))}
          <Button
            type="button"
            variant="outline"
            className="h-9 gap-2 self-start font-normal"
            disabled={draft.properties.length >= MAX_PROPERTIES}
            onClick={() => setDraft((current) => ({ ...current, properties: [...current.properties, emptyProperty()] }))}
          >
            <Plus className="size-4" aria-hidden />
            {t("schemas.editor.addProperty")}
          </Button>
        </div>
      </Panel>

      <p id={problemId} role="alert" className="text-[13px] text-destructive empty:hidden">
        {problem
          ? typeof problem.field === "number"
            ? t("schemas.problemAt", {
                label: t("schemas.editor.property", { index: problem.field + 1 }),
                error: t(problem.error),
              })
            : t(problem.error)
          : error
            ? t(error)
            : ""}
      </p>
      <div className="flex gap-3">
        <Button type="submit" className={primaryBtn} disabled={pending}>
          {t("schemas.editor.save")}
        </Button>
        <Link
          href={schemaHref(existing ? `/schemas/${encodeURIComponent(existing)}` : "/schemas", siteId)}
          className={cn(buttonVariants({ variant: "outline" }), "h-9 font-normal")}
        >
          {t("schemas.editor.cancel")}
        </Link>
      </div>
    </form>
  );
}

function PropertyRow({
  index,
  property,
  invalid,
  problemId,
  onChange,
  onRemove,
}: {
  index: number;
  property: PropertyDraft;
  invalid: boolean;
  problemId: string;
  onChange: (change: Partial<PropertyDraft>) => void;
  onRemove: () => void;
}) {
  const id = `property-${index}`;
  const label = t("schemas.editor.property", { index: index + 1 });
  const boolean = property.type.startsWith("boolean");
  return (
    <fieldset
      className="grid gap-3 rounded-lg border border-border p-3 md:grid-cols-[minmax(0,1.3fr)_9rem_auto_minmax(0,1.3fr)_minmax(0,1.3fr)_auto] md:items-end"
    >
      <legend className="sr-only">{label}</legend>
      <div className="flex flex-col gap-1.5">
        <Label htmlFor={`${id}-path`} className="text-xs font-normal text-muted-foreground">
          {t("schemas.editor.path")}
        </Label>
        <Input
          id={`${id}-path`}
          value={property.path}
          onChange={(e) => onChange({ path: e.target.value })}
          aria-invalid={invalid || undefined}
          aria-describedby={invalid ? problemId : undefined}
          className="h-9 font-mono text-xs"
          maxLength={200}
        />
      </div>
      <div className="flex flex-col gap-1.5">
        <Label id={`${id}-type-label`} className="text-xs font-normal text-muted-foreground">
          {t("schemas.editor.type")}
        </Label>
        <Select
          value={property.type}
          onValueChange={(value) =>
            onChange({ type: (value ?? "string") as PropertyType, seenTypes: [], ...(String(value).startsWith("boolean") ? { allowedValues: "" } : {}) })
          }
        >
          <SelectTrigger className="h-9 w-full font-mono text-xs" aria-labelledby={`${id}-type-label`}>
            <SelectValue />
          </SelectTrigger>
          <SelectContent>
            {PROPERTY_TYPES.map((type) => (
              <SelectItem key={type} value={type} className="font-mono text-xs">
                {type}
              </SelectItem>
            ))}
          </SelectContent>
        </Select>
      </div>
      <div className="flex flex-col gap-1.5">
        <Label htmlFor={`${id}-required`} className="text-xs font-normal text-muted-foreground">
          {t("schemas.editor.required")}
        </Label>
        <div className="flex h-9 items-center">
          <Switch id={`${id}-required`} checked={property.required} onCheckedChange={(checked: boolean) => onChange({ required: checked })} />
        </div>
      </div>
      <div className="flex flex-col gap-1.5">
        <Label htmlFor={`${id}-allowed`} className="text-xs font-normal text-muted-foreground">
          {t("schemas.editor.allowed")}
        </Label>
        <Input
          id={`${id}-allowed`}
          value={property.allowedValues}
          onChange={(e) => onChange({ allowedValues: e.target.value })}
          placeholder={t("schemas.editor.allowedHint")}
          disabled={boolean}
          className="h-9 text-xs"
        />
      </div>
      <div className="flex flex-col gap-1.5">
        <Label htmlFor={`${id}-description`} className="text-xs font-normal text-muted-foreground">
          {t("schemas.editor.propertyDescription")}
        </Label>
        <Input
          id={`${id}-description`}
          value={property.description}
          onChange={(e) => onChange({ description: e.target.value })}
          className="h-9 text-xs"
          maxLength={520}
        />
      </div>
      <Button
        type="button"
        variant="ghost"
        size="icon"
        className="size-9"
        aria-label={t("schemas.editor.removeProperty", { path: property.path || label })}
        onClick={onRemove}
      >
        <Trash2 className="size-4" aria-hidden />
      </Button>
      {property.seenTypes.length > 0 && (
        <p className="flex items-center gap-1.5 text-xs text-amber-800 md:col-span-6">
          <TriangleAlert className="size-3.5" aria-hidden />
          {t("schemas.editor.seenTypes", { types: property.seenTypes.join(", ") })}
        </p>
      )}
    </fieldset>
  );
}
