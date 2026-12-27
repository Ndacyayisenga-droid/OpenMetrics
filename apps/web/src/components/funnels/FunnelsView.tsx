"use client";

import { useState, useTransition, type FormEvent, type ReactNode } from "react";
import { useQueryState } from "nuqs";
import { Funnel, Pencil, Plus, Trash2, X } from "lucide-react";
import { EmptyState } from "@/components/common/EmptyState";
import { MetricInfo } from "@/components/common/MetricInfo";
import { PageHeader } from "@/components/common/PageHeader";
import { Panel } from "@/components/common/Panel";
import { ShareBar } from "@/components/common/ShareBar";
import { usePageTransition } from "@/components/layout/PageTransition";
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
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { deleteFunnel, saveFunnel, type FunnelField, type FunnelInput } from "@/lib/data/funnel-actions";
import type { FunnelDef, FunnelStepDef, FunnelStepResult, FunnelStepType, FunnelsData } from "@/lib/data/types";
import { formatNumber, formatPercent, t, type MessageKey } from "@/lib/messages";
import { funnelParser } from "@/lib/search-params";
import { useIdempotencyKey } from "@/lib/use-idempotency-key";

/** The limits of the Funnels API (contracts/openapi.yaml, FunnelList, FunnelInput and FunnelName). */
export const MAX_FUNNELS = 20;
export const MAX_STEPS = 8;
const MIN_STEPS = 2;
const MAX_NAME = 60;
const PATH_RE = /^\/\S{0,499}$/;
const EVENT_NAME_RE = /^[A-Za-z0-9_.:-]{1,120}$/;

const STEP_TYPES: FunnelStepType[] = ["pageview", "event"];

const primaryBtn = "h-9 bg-violet-600 px-3 font-normal text-white hover:bg-violet-700";

/** What completes a step: "Page /pricing", "Event signup". */
export function stepTarget(step: FunnelStepDef): string {
  return step.type === "pageview"
    ? t("goals.target.pageview", { path: step.path ?? "" })
    : t("goals.target.event", { name: step.eventName ?? "" });
}

/** The message of an error, with the limits it mentions. */
const message = (key: MessageKey) =>
  t(key, { max: String(MAX_FUNNELS), maxName: String(MAX_NAME), maxSteps: String(MAX_STEPS) });

/** Checks a funnel as the form has it; the API checks it again. */
function invalid(input: FunnelInput): { error: MessageKey; field?: FunnelField } | null {
  const name = input.name.trim();
  if (!name || name.length > MAX_NAME) return { error: "funnels.nameInvalid", field: "name" };
  if (input.steps.length < MIN_STEPS || input.steps.length > MAX_STEPS) return { error: "funnels.stepCount" };
  for (const [index, step] of input.steps.entries()) {
    const target = step.target.trim();
    if (step.type === "pageview" && !PATH_RE.test(target)) return { error: "goals.pathInvalid", field: index };
    if (step.type === "event" && (!EVENT_NAME_RE.test(target) || target === "pageview")) {
      return { error: "goals.eventNameInvalid", field: index };
    }
  }
  return null;
}

function initialInput(funnel: FunnelDef | null): FunnelInput {
  return funnel
    ? {
        name: funnel.name,
        steps: funnel.steps.map((step) => ({ type: step.type, target: step.path ?? step.eventName ?? "" })),
      }
    : {
        name: "",
        steps: [
          { type: "pageview", target: "" },
          { type: "pageview", target: "" },
        ],
      };
}

/** Creates a funnel, or edits `funnel`: its name and 2 to 8 steps. */
function FunnelDialog({
  siteId,
  funnel,
  onOpenChange,
  onSaved,
}: {
  siteId: string;
  funnel: FunnelDef | null;
  onOpenChange: (open: boolean) => void;
  onSaved: (id: string) => void;
}) {
  const [input, setInput] = useState<FunnelInput>(() => initialInput(funnel));
  const [error, setError] = useState<{ error: MessageKey; field?: FunnelField } | null>(null);
  const [pending, startTransition] = useTransition();
  const saving = useIdempotencyKey();
  const id = funnel ? `funnel-${funnel.id}` : "funnel-new";

  const setStep = (index: number, change: Partial<FunnelInput["steps"][number]>) =>
    setInput({ ...input, steps: input.steps.map((step, i) => (i === index ? { ...step, ...change } : step)) });

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (pending) return;
    const problem = invalid(input);
    setError(problem);
    if (problem) return;
    const key = saving.keyFor({ siteId, funnel: funnel?.id ?? null, input });
    startTransition(async () => {
      const result = await saveFunnel(siteId, funnel?.id ?? null, input, key);
      if (result.ok) {
        saving.reset();
        onSaved(result.id);
        return;
      }
      if (!result.keepKey) saving.reset();
      setError({ error: result.error, field: result.field });
    });
  }

  const errorFor = (field: FunnelField) => (error?.field === field ? `${id}-error` : undefined);

  return (
    <Dialog open onOpenChange={onOpenChange}>
      <DialogContent className="gap-5 p-6 sm:max-w-lg">
        <DialogHeader>
          <DialogTitle className="text-base font-medium">
            {t(funnel ? "funnels.dialog.editTitle" : "funnels.dialog.createTitle")}
          </DialogTitle>
          <DialogDescription>{t("funnels.dialog.text")}</DialogDescription>
        </DialogHeader>
        <form id={id} onSubmit={submit} className="flex flex-col gap-4" noValidate>
          <div className="flex flex-col gap-2">
            <Label htmlFor={`${id}-name`} className="font-normal">{t("funnels.field.name")}</Label>
            <Input
              id={`${id}-name`}
              value={input.name}
              onChange={(e) => setInput({ ...input, name: e.target.value })}
              placeholder={t("funnels.field.namePlaceholder")}
              aria-invalid={error?.field === "name" ? true : undefined}
              aria-describedby={errorFor("name")}
              autoFocus
              className="h-9"
            />
          </div>
          <fieldset className="flex flex-col gap-3" aria-describedby={`${id}-steps-hint`}>
            <legend className="mb-2 text-sm">{t("funnels.steps")}</legend>
            <ol className="flex flex-col gap-3">
              {input.steps.map((step, index) => {
                const number = String(index + 1);
                return (
                  <li key={index} className="flex items-center gap-2">
                    <span className="w-5 shrink-0 text-right text-[13px] text-muted-foreground tabular-nums" aria-hidden>
                      {number}.
                    </span>
                    <Select
                      value={step.type}
                      onValueChange={(value) => setStep(index, { type: (value ?? "pageview") as FunnelStepType })}
                    >
                      <SelectTrigger className="h-9 w-36 shrink-0" aria-label={t("funnels.field.type", { number })}>
                        <SelectValue>
                          {(value: FunnelStepType) => t(`funnels.type.${value}` satisfies MessageKey)}
                        </SelectValue>
                      </SelectTrigger>
                      <SelectContent>
                        {STEP_TYPES.map((type) => (
                          <SelectItem key={type} value={type}>{t(`funnels.type.${type}` satisfies MessageKey)}</SelectItem>
                        ))}
                      </SelectContent>
                    </Select>
                    <Input
                      value={step.target}
                      onChange={(e) => setStep(index, { target: e.target.value })}
                      placeholder={step.type === "pageview" ? "/pricing" : "signup"}
                      aria-label={t("funnels.field.target", { number })}
                      aria-invalid={error?.field === index ? true : undefined}
                      aria-describedby={errorFor(index)}
                      autoComplete="off"
                      spellCheck={false}
                      className="h-9 min-w-0 flex-1 font-mono text-[13px]"
                    />
                    <Button
                      type="button"
                      variant="ghost"
                      size="icon"
                      className="size-8 shrink-0 text-muted-foreground"
                      aria-label={t("funnels.removeStep", { number })}
                      disabled={input.steps.length <= MIN_STEPS}
                      onClick={() => setInput({ ...input, steps: input.steps.filter((_, i) => i !== index) })}
                    >
                      <X className="size-4" aria-hidden />
                    </Button>
                  </li>
                );
              })}
            </ol>
            <div className="flex flex-wrap items-center justify-between gap-2">
              <p id={`${id}-steps-hint`} className="text-[13px] text-muted-foreground">
                {t("funnels.stepsHint", { max: String(MAX_STEPS) })}
              </p>
              <Button
                type="button"
                variant="outline"
                className="h-8 px-3 font-normal"
                disabled={input.steps.length >= MAX_STEPS}
                onClick={() => setInput({ ...input, steps: [...input.steps, { type: "pageview", target: "" }] })}
              >
                <Plus className="size-4" aria-hidden />
                {t("funnels.addStep")}
              </Button>
            </div>
          </fieldset>
          <p id={`${id}-error`} role="alert" className="text-[13px] text-destructive empty:hidden">
            {error ? message(error.error) : ""}
          </p>
        </form>
        <DialogFooter className="-mx-6 -mb-6 px-6">
          <DialogClose render={<Button variant="outline" className="h-9 font-normal" />}>
            {t("common.cancel")}
          </DialogClose>
          <Button type="submit" form={id} disabled={pending} className={primaryBtn}>
            {pending ? t("funnels.saving") : t(funnel ? "funnels.save" : "funnels.create")}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}

/** Asks before deleting a funnel. */
function DeleteFunnelDialog({
  siteId,
  funnel,
  onOpenChange,
  onDeleted,
}: {
  siteId: string;
  funnel: FunnelDef | null;
  onOpenChange: (open: boolean) => void;
  onDeleted: () => void;
}) {
  const [error, setError] = useState<MessageKey | null>(null);
  const [pending, startTransition] = useTransition();
  const deleting = useIdempotencyKey();

  function confirm() {
    if (!funnel || pending) return;
    const key = deleting.keyFor({ siteId, funnel: funnel.id });
    startTransition(async () => {
      const result = await deleteFunnel(siteId, funnel.id, key);
      if (result.ok) {
        deleting.reset();
        onDeleted();
        return;
      }
      if (!result.keepKey) deleting.reset();
      setError(result.error);
    });
  }

  return (
    <Dialog
      open={funnel !== null}
      onOpenChange={(next: boolean) => {
        if (!next) setError(null);
        onOpenChange(next);
      }}
    >
      <DialogContent className="gap-5 p-6 sm:max-w-sm">
        <DialogHeader>
          <DialogTitle className="text-base font-medium">
            {t("funnels.confirmDeleteTitle", { name: funnel?.name ?? "" })}
          </DialogTitle>
          <DialogDescription>{t("funnels.confirmDeleteText")}</DialogDescription>
        </DialogHeader>
        <p role="alert" className="text-[13px] text-destructive empty:hidden">{error ? message(error) : ""}</p>
        <DialogFooter className="-mx-6 -mb-6 px-6">
          <DialogClose render={<Button variant="outline" className="h-9 font-normal" />}>
            {t("common.cancel")}
          </DialogClose>
          <Button variant="destructive" disabled={pending} onClick={confirm} className="h-9 font-normal">
            {t("funnels.confirmDelete")}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}

/** The steps of a funnel as an ordered list of bars: visits, share of the first step and drop-off. */
export function FunnelSteps({ steps }: { steps: FunnelStepResult[] }) {
  const first = steps[0]?.visits ?? 0;
  const last = steps.at(-1);
  return (
    <div className="flex flex-col gap-5">
      <ol className="flex flex-col gap-5">
        {steps.map((step, index) => (
          <li key={index} className="flex flex-col gap-2">
            <div className="flex flex-wrap items-baseline justify-between gap-x-4 gap-y-1">
              <p className="min-w-0 text-sm">
                <span className="text-muted-foreground">{t("funnels.stepLabel", { number: String(index + 1) })} · </span>
                <span className="font-mono text-[13px]">{stepTarget(step)}</span>
              </p>
              <p className="text-sm tabular-nums">
                {t("funnels.visits", { visits: formatNumber(step.visits) })}
                {step.conversionRate !== null && index > 0 && (
                  <span className="text-muted-foreground">
                    {" · "}
                    {t("funnels.ofFirst", { rate: formatPercent(step.conversionRate) })}
                  </span>
                )}
              </p>
            </div>
            <ShareBar
              value={step.conversionRate ?? 0}
              max={100}
              label={t("funnels.stepLabel", { number: String(index + 1) })}
              className="[&_[data-slot=progress-track]]:h-3"
            />
            {index > 0 && step.dropOffRate !== null && (
              <p className="text-[13px] text-muted-foreground tabular-nums">
                {t("funnels.dropOff", { count: formatNumber(step.dropOff), rate: formatPercent(step.dropOffRate) })}
              </p>
            )}
          </li>
        ))}
      </ol>
      <p className="text-sm text-muted-foreground">
        {first === 0 || last?.conversionRate == null
          ? t("funnels.noVisits")
          : t("funnels.overall", { rate: formatPercent(last.conversionRate) })}
      </p>
    </div>
  );
}

/**
 * The Funnels page: the selected funnel's steps in the URL's range, a picker for the site's funnels (`?funnel=`), and
 * creating, editing and deleting them. Owners, admins and editors may change funnels; viewers see them without the
 * controls to change them (the API refuses them anyway).
 */
export function FunnelsView({
  siteId,
  data,
  subtitle,
  filters,
  canEdit,
}: {
  siteId: string | null;
  data: FunnelsData;
  subtitle: string;
  /** Whether the caller's role may change funnels (`roleAccess().canEditAnalysis`). */
  canEdit: boolean;
  /** The filter bar: the steps follow the URL's filters. */
  filters?: ReactNode;
}) {
  const [, setFunnel] = useQueryState("funnel", funnelParser);
  const startTransition = usePageTransition();
  const [editing, setEditing] = useState<{ funnel: FunnelDef | null; version: number } | null>(null);
  const [deleting, setDeleting] = useState<FunnelDef | null>(null);
  const [status, setStatus] = useState<MessageKey | null>(null);
  const full = data.funnels.length >= MAX_FUNNELS;
  const selected = data.selected;

  const choose = (id: string | null) => void setFunnel(id, { startTransition });
  const create = () => {
    setStatus(null);
    setEditing({ funnel: null, version: Date.now() });
  };
  const newFunnel = siteId && canEdit ? (
    <Button className={primaryBtn} onClick={create} disabled={full} title={full ? message("funnels.max") : undefined}>
      <Plus className="size-4" aria-hidden />
      {t("funnels.new")}
    </Button>
  ) : undefined;

  return (
    <>
      <PageHeader title={t("funnelsPage.title")} subtitle={subtitle} actions={newFunnel} />
      {filters}
      {siteId && !canEdit && <p className="text-sm text-muted-foreground">{t("funnels.readOnly")}</p>}
      <p role="status" className="text-sm text-success empty:hidden">{status ? t(status) : ""}</p>

      {!selected ? (
        <Panel title={t("funnelsPage.title")}>
          <EmptyState
            icon={Funnel}
            title={t("empty.noFunnels.title")}
            description={t("empty.noFunnels.text")}
            action={newFunnel}
          />
        </Panel>
      ) : (
        <Panel
          title={selected.funnel.name}
          info={<MetricInfo ids={["funnel-steps"]} label={t("glossary.funnel-steps.term")} />}
          action={
            <div className="flex items-center gap-1">
              {data.funnels.length > 1 && (
                <Select value={selected.funnel.id} onValueChange={(value) => choose(value as string)}>
                  <SelectTrigger className="h-8 w-44" aria-label={t("funnels.choose")}>
                    <SelectValue>
                      {(value: string) => data.funnels.find((funnel) => funnel.id === value)?.name ?? ""}
                    </SelectValue>
                  </SelectTrigger>
                  <SelectContent>
                    {data.funnels.map((funnel) => (
                      <SelectItem key={funnel.id} value={funnel.id}>{funnel.name}</SelectItem>
                    ))}
                  </SelectContent>
                </Select>
              )}
              {siteId && canEdit && (
                <>
                  <Button
                    variant="ghost"
                    size="icon"
                    className="size-8 text-muted-foreground"
                    aria-label={t("funnels.edit", { name: selected.funnel.name })}
                    onClick={() => {
                      setStatus(null);
                      setEditing({ funnel: selected.funnel, version: Date.now() });
                    }}
                  >
                    <Pencil className="size-4" aria-hidden />
                  </Button>
                  <Button
                    variant="ghost"
                    size="icon"
                    className="size-8 text-muted-foreground hover:text-destructive"
                    aria-label={t("funnels.delete", { name: selected.funnel.name })}
                    onClick={() => {
                      setStatus(null);
                      setDeleting(selected.funnel);
                    }}
                  >
                    <Trash2 className="size-4" aria-hidden />
                  </Button>
                </>
              )}
            </div>
          }
        >
          <FunnelSteps steps={selected.steps} />
        </Panel>
      )}

      {siteId && canEdit && editing && (
        <FunnelDialog
          // A new dialog for each opening, so it starts from the funnel as it is now.
          key={`${editing.funnel?.id ?? "new"}-${editing.version}`}
          siteId={siteId}
          funnel={editing.funnel}
          onOpenChange={(open) => !open && setEditing(null)}
          onSaved={(id) => {
            setEditing(null);
            setStatus("funnels.saved");
            choose(id);
          }}
        />
      )}
      {siteId && canEdit && (
        <DeleteFunnelDialog
          siteId={siteId}
          funnel={deleting}
          onOpenChange={(open) => !open && setDeleting(null)}
          onDeleted={() => {
            setDeleting(null);
            setStatus("funnels.deleted");
            choose(null);
          }}
        />
      )}
    </>
  );
}
