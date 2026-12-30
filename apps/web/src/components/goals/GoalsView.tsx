"use client";

import { useState, useTransition, type FormEvent, type ReactNode } from "react";
import { Pencil, Plus, Target, Trash2 } from "lucide-react";
import { EmptyState } from "@/components/common/EmptyState";
import { ChangeBadge } from "@/components/common/MetricCard";
import { MetricInfo } from "@/components/common/MetricInfo";
import { PageHeader } from "@/components/common/PageHeader";
import { Panel } from "@/components/common/Panel";
import { ShareBar } from "@/components/common/ShareBar";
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
import { deleteGoal, saveGoal, type GoalField, type GoalInput } from "@/lib/data/goal-actions";
import type { GoalCountBy, GoalRow, GoalType } from "@/lib/data/types";
import { formatMoney, formatNumber, formatPercent, t, type MessageKey } from "@/lib/messages";
import { useIdempotencyKey } from "@/lib/use-idempotency-key";

/** The limits of the Goals API (contracts/openapi.yaml, GoalList and GoalName). */
export const MAX_GOALS = 20;
const MAX_NAME = 60;
const PATH_RE = /^\/\S{0,499}$/;
const EVENT_NAME_RE = /^[A-Za-z0-9_.:-]{1,120}$/;

const GOAL_TYPES: GoalType[] = ["pageview", "event", "revenue"];
const COUNT_BY: GoalCountBy[] = ["visits", "visitors"];

const primaryBtn = "h-9 bg-violet-600 px-3 font-normal text-white hover:bg-violet-700";

/** What completes a goal, for its row: "Page /pricing", "Event signup". */
export function goalTarget(goal: Pick<GoalRow, "type" | "path" | "eventName">): string {
  return goal.type === "pageview"
    ? t("goals.target.pageview", { path: goal.path ?? "" })
    : t(`goals.target.${goal.type}` satisfies MessageKey, { name: goal.eventName ?? "" });
}

/** The message of an error, with the limits it mentions. */
const message = (key: MessageKey) =>
  t(key, { maxGoals: String(MAX_GOALS), maxName: String(MAX_NAME), max: String(MAX_GOALS) });

/** Checks a goal as the form has it; the API checks it again. */
function invalid(input: GoalInput): { error: MessageKey; field: GoalField } | null {
  const name = input.name.trim();
  if (!name || name.length > MAX_NAME) return { error: "goals.nameInvalid", field: "name" };
  const target = input.target.trim();
  if (input.type === "pageview") {
    return PATH_RE.test(target) ? null : { error: "goals.pathInvalid", field: "target" };
  }
  return EVENT_NAME_RE.test(target) && target !== "pageview" ? null : { error: "goals.eventNameInvalid", field: "target" };
}

/** Creates a goal, or edits `goal`. */
function GoalDialog({
  siteId,
  goal,
  open,
  onOpenChange,
  onSaved,
}: {
  siteId: string;
  goal: GoalRow | null;
  open: boolean;
  onOpenChange: (open: boolean) => void;
  onSaved: () => void;
}) {
  const [input, setInput] = useState<GoalInput>(() => initialInput(goal));
  const [error, setError] = useState<{ error: MessageKey; field?: GoalField } | null>(null);
  const [pending, startTransition] = useTransition();
  const saving = useIdempotencyKey();
  const id = goal ? `goal-${goal.id}` : "goal-new";

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (pending) return;
    const problem = invalid(input);
    setError(problem);
    if (problem) return;
    const key = saving.keyFor({ siteId, goal: goal?.id ?? null, input });
    startTransition(async () => {
      const result = await saveGoal(siteId, goal?.id ?? null, input, key);
      if (result.ok) {
        saving.reset();
        onSaved();
        return;
      }
      if (!result.keepKey) saving.reset();
      setError({ error: result.error, field: result.field });
    });
  }

  const describedBy = (field: GoalField, hint?: string) =>
    [hint, error?.field === field ? `${id}-error` : undefined].filter(Boolean).join(" ") || undefined;

  return (
    <Dialog
      open={open}
      onOpenChange={(next: boolean) => {
        if (!next) setError(null);
        onOpenChange(next);
      }}
    >
      <DialogContent className="gap-5 p-6 sm:max-w-md">
        <DialogHeader>
          <DialogTitle className="text-base font-medium">
            {t(goal ? "goals.dialog.editTitle" : "goals.dialog.createTitle")}
          </DialogTitle>
          <DialogDescription>{t("goals.dialog.text")}</DialogDescription>
        </DialogHeader>
        <form id={id} onSubmit={submit} className="flex flex-col gap-4" noValidate>
          <div className="flex flex-col gap-2">
            <Label htmlFor={`${id}-name`} className="font-normal">{t("goals.field.name")}</Label>
            <Input
              id={`${id}-name`}
              value={input.name}
              onChange={(e) => setInput({ ...input, name: e.target.value })}
              placeholder={t("goals.field.namePlaceholder")}
              maxLength={MAX_NAME + 20}
              aria-invalid={error?.field === "name" ? true : undefined}
              aria-describedby={describedBy("name")}
              autoFocus
              className="h-9"
            />
          </div>
          <div className="flex flex-col gap-2">
            <Label id={`${id}-type-label`} className="font-normal">{t("goals.field.type")}</Label>
            <Select
              value={input.type}
              onValueChange={(value) => setInput({ ...input, type: (value ?? "pageview") as GoalType })}
            >
              <SelectTrigger className="h-9 w-full" aria-labelledby={`${id}-type-label`}>
                <SelectValue>{(value: GoalType) => t(`goals.type.${value}` satisfies MessageKey)}</SelectValue>
              </SelectTrigger>
              <SelectContent>
                {GOAL_TYPES.map((type) => (
                  <SelectItem key={type} value={type}>{t(`goals.type.${type}` satisfies MessageKey)}</SelectItem>
                ))}
              </SelectContent>
            </Select>
          </div>
          <div className="flex flex-col gap-2">
            <Label htmlFor={`${id}-target`} className="font-normal">
              {t(input.type === "pageview" ? "goals.field.path" : "goals.field.eventName")}
            </Label>
            <Input
              id={`${id}-target`}
              value={input.target}
              onChange={(e) => setInput({ ...input, target: e.target.value })}
              placeholder={input.type === "pageview" ? "/pricing" : "signup"}
              autoComplete="off"
              spellCheck={false}
              aria-invalid={error?.field === "target" ? true : undefined}
              aria-describedby={describedBy("target", `${id}-target-hint`)}
              className="h-9 font-mono text-[13px]"
            />
            <p id={`${id}-target-hint`} className="text-[13px] text-muted-foreground">
              {t(input.type === "pageview" ? "goals.field.pathHint" : "goals.field.eventNameHint")}
            </p>
          </div>
          <div className="flex flex-col gap-2">
            <Label id={`${id}-count-label`} className="font-normal">{t("goals.field.countBy")}</Label>
            <Select
              value={input.countBy}
              onValueChange={(value) => setInput({ ...input, countBy: (value ?? "visits") as GoalCountBy })}
            >
              <SelectTrigger className="h-9 w-full" aria-labelledby={`${id}-count-label`}>
                <SelectValue>
                  {(value: GoalCountBy) => t(`goals.countByOption.${value}` satisfies MessageKey)}
                </SelectValue>
              </SelectTrigger>
              <SelectContent>
                {COUNT_BY.map((countBy) => (
                  <SelectItem key={countBy} value={countBy}>
                    {t(`goals.countByOption.${countBy}` satisfies MessageKey)}
                  </SelectItem>
                ))}
              </SelectContent>
            </Select>
          </div>
          <p id={`${id}-error`} role="alert" className="text-[13px] text-destructive empty:hidden">
            {error ? message(error.error) : ""}
          </p>
        </form>
        <DialogFooter className="-mx-6 -mb-6 px-6">
          <DialogClose render={<Button variant="outline" className="h-9 font-normal" />}>
            {t("common.cancel")}
          </DialogClose>
          <Button type="submit" form={id} disabled={pending} className={primaryBtn}>
            {pending ? t("goals.saving") : t(goal ? "goals.save" : "goals.create")}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}

function initialInput(goal: GoalRow | null): GoalInput {
  return goal
    ? { name: goal.name, type: goal.type, target: goal.path ?? goal.eventName ?? "", countBy: goal.countBy }
    : { name: "", type: "pageview", target: "", countBy: "visits" };
}

/** Asks before deleting a goal. */
function DeleteGoalDialog({
  siteId,
  goal,
  onOpenChange,
  onDeleted,
}: {
  siteId: string;
  goal: GoalRow | null;
  onOpenChange: (open: boolean) => void;
  onDeleted: () => void;
}) {
  const [error, setError] = useState<MessageKey | null>(null);
  const [pending, startTransition] = useTransition();
  const deleting = useIdempotencyKey();

  function confirm() {
    if (!goal || pending) return;
    const key = deleting.keyFor({ siteId, goal: goal.id });
    startTransition(async () => {
      const result = await deleteGoal(siteId, goal.id, key);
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
      open={goal !== null}
      onOpenChange={(next: boolean) => {
        if (!next) setError(null);
        onOpenChange(next);
      }}
    >
      <DialogContent className="gap-5 p-6 sm:max-w-sm">
        <DialogHeader>
          <DialogTitle className="text-base font-medium">
            {t("goals.confirmDeleteTitle", { name: goal?.name ?? "" })}
          </DialogTitle>
          <DialogDescription>{t("goals.confirmDeleteText")}</DialogDescription>
        </DialogHeader>
        <p role="alert" className="text-[13px] text-destructive empty:hidden">{error ? message(error) : ""}</p>
        <DialogFooter className="-mx-6 -mb-6 px-6">
          <DialogClose render={<Button variant="outline" className="h-9 font-normal" />}>
            {t("common.cancel")}
          </DialogClose>
          <Button variant="destructive" disabled={pending} onClick={confirm} className="h-9 font-normal">
            {t("goals.confirmDelete")}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}

/** The conversion rate as text and as a bar, or "No visits" without any. */
export function RateCell({ goal }: { goal: GoalRow }) {
  if (goal.rate === null) return <span className="text-[13px] text-muted-foreground">{t("goals.noRate")}</span>;
  return (
    <div
      className="flex min-w-32 items-center gap-3"
      title={t("goals.rateOf", { conversions: formatNumber(goal.conversions), total: formatNumber(goal.total) })}
    >
      <ShareBar value={goal.rate} max={100} label={goal.name} className="flex-1" />
      <span className="w-14 text-right text-sm tabular-nums">{formatPercent(goal.rate)}</span>
    </div>
  );
}

/** A revenue goal's revenue with its change, for its row; nothing for other goals. */
export function RevenueCell({
  goal,
  currency,
  comparedWith,
}: {
  goal: GoalRow;
  currency: string;
  comparedWith: string | null;
}) {
  if (goal.revenue === null) return null;
  return (
    <>
      {formatMoney(goal.revenue, currency)}
      {goal.revenueChange !== null && (
        <span className="ml-2 text-xs">
          <ChangeBadge value={goal.revenueChange} title={comparedWith ?? undefined} />
        </span>
      )}
    </>
  );
}

/** The reporting currency when one of the goals is a revenue goal, for a revenue column; else null. */
export const revenueCurrency = (goals: GoalRow[], currency: string | null): string | null =>
  currency && goals.some((goal) => goal.revenue !== null) ? currency : null;

/**
 * The Goals page: the site's goals with their conversions and conversion rate in the URL's range, and creating,
 * editing and deleting them. Owners, admins and editors may change goals; viewers see them without the controls to
 * change them (the API refuses them anyway). With a revenue goal, a column gives revenue goals' revenue.
 */
export function GoalsView({
  siteId,
  goals,
  subtitle,
  filters,
  canEdit,
  comparedWith = null,
  currency = null,
}: {
  siteId: string | null;
  goals: GoalRow[];
  subtitle: string;
  /** What the conversions' changes compare with, as their tooltip; null without a comparison. */
  comparedWith?: string | null;
  /** The reporting currency, of revenue goals' revenue; null without data. */
  currency?: string | null;
  /** Whether the caller's role may change goals (`roleAccess().canEditAnalysis`). */
  canEdit: boolean;
  /** The filter bar: conversions follow the URL's filters. */
  filters?: ReactNode;
}) {
  const [editing, setEditing] = useState<{ goal: GoalRow | null; version: number } | null>(null);
  const [deleting, setDeleting] = useState<GoalRow | null>(null);
  const [status, setStatus] = useState<MessageKey | null>(null);
  const full = goals.length >= MAX_GOALS;
  const revenueIn = revenueCurrency(goals, currency);

  const create = () => {
    setStatus(null);
    setEditing({ goal: null, version: Date.now() });
  };
  const newGoal = siteId && canEdit ? (
    <Button className={primaryBtn} onClick={create} disabled={full} title={full ? message("goals.max") : undefined}>
      <Plus className="size-4" aria-hidden />
      {t("goalsPage.newGoal")}
    </Button>
  ) : undefined;

  return (
    <>
      <PageHeader title={t("goalsPage.title")} subtitle={subtitle} actions={newGoal} />
      {filters}
      {siteId && !canEdit && <p className="text-sm text-muted-foreground">{t("goals.readOnly")}</p>}
      <p role="status" className="text-sm text-success empty:hidden">{status ? t(status) : ""}</p>

      <Panel
        title={t("goalsPage.yourGoals")}
        info={
          <MetricInfo
            ids={revenueIn ? ["conversions", "conversion-rate", "revenue"] : ["conversions", "conversion-rate"]}
            label={t("goalsPage.yourGoals")}
          />
        }
      >
        {goals.length === 0 ? (
          <EmptyState icon={Target} title={t("empty.noGoals.title")} description={t("empty.noGoals.text")} action={newGoal} />
        ) : (
          <div className="relative -mx-2 overflow-x-auto">
            <table className="w-full min-w-[40rem] text-sm">
              <thead>
                <tr className="text-left text-[13px] text-muted-foreground">
                  <th scope="col" className="px-2 pb-3 font-normal">{t("goals.col.goal")}</th>
                  <th scope="col" className="px-2 pb-3 font-normal">{t("goals.col.countBy")}</th>
                  <th scope="col" className="px-2 pb-3 text-right font-normal">{t("goals.col.conversions")}</th>
                  <th scope="col" className="px-2 pb-3 font-normal">{t("goals.col.rate")}</th>
                  {revenueIn && (
                    <th scope="col" className="px-2 pb-3 text-right font-normal">{t("goals.col.revenue")}</th>
                  )}
                  {canEdit && (
                    <th scope="col" className="px-2 pb-3 text-right font-normal">
                      <span className="sr-only">{t("goals.col.actions")}</span>
                    </th>
                  )}
                </tr>
              </thead>
              <tbody className="divide-y divide-border">
                {goals.map((goal) => (
                  <tr key={goal.id}>
                    <th scope="row" className="px-2 py-3 text-left font-normal">
                      <p className="truncate">{goal.name}</p>
                      <p className="truncate font-mono text-[12px] text-muted-foreground">{goalTarget(goal)}</p>
                    </th>
                    <td className="px-2 py-3 text-muted-foreground">
                      {t(`goals.countBy.${goal.countBy}` satisfies MessageKey)}
                    </td>
                    <td className="px-2 py-3 text-right tabular-nums">
                      {formatNumber(goal.conversions)}
                      {goal.change !== null && (
                        <span className="ml-2 text-xs">
                          <ChangeBadge value={goal.change} title={comparedWith ?? undefined} />
                        </span>
                      )}
                    </td>
                    <td className="px-2 py-3">
                      <RateCell goal={goal} />
                    </td>
                    {revenueIn && (
                      <td className="px-2 py-3 text-right whitespace-nowrap tabular-nums">
                        <RevenueCell goal={goal} currency={revenueIn} comparedWith={comparedWith} />
                      </td>
                    )}
                    {canEdit && (
                      <td className="px-2 py-3">
                        <div className="flex justify-end gap-1">
                          <Button
                            variant="ghost"
                            size="icon"
                            className="size-8 text-muted-foreground"
                            aria-label={t("goals.edit", { name: goal.name })}
                            onClick={() => {
                              setStatus(null);
                              setEditing({ goal, version: Date.now() });
                            }}
                          >
                            <Pencil className="size-4" aria-hidden />
                          </Button>
                          <Button
                            variant="ghost"
                            size="icon"
                            className="size-8 text-muted-foreground hover:text-destructive"
                            aria-label={t("goals.delete", { name: goal.name })}
                            onClick={() => {
                              setStatus(null);
                              setDeleting(goal);
                            }}
                          >
                            <Trash2 className="size-4" aria-hidden />
                          </Button>
                        </div>
                      </td>
                    )}
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </Panel>

      {siteId && canEdit && editing && (
        <GoalDialog
          // A new dialog for each opening, so it starts from the goal as it is now.
          key={`${editing.goal?.id ?? "new"}-${editing.version}`}
          siteId={siteId}
          goal={editing.goal}
          open
          onOpenChange={(open) => !open && setEditing(null)}
          onSaved={() => {
            setEditing(null);
            setStatus("goals.saved");
          }}
        />
      )}
      {siteId && canEdit && (
        <DeleteGoalDialog
          siteId={siteId}
          goal={deleting}
          onOpenChange={(open) => !open && setDeleting(null)}
          onDeleted={() => {
            setDeleting(null);
            setStatus("goals.deleted");
          }}
        />
      )}
    </>
  );
}
