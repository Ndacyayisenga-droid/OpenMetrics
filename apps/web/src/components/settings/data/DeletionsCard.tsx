"use client";

import type { Schemas } from "@openmetrics/api-client";
import { useState, useTransition, type FormEvent } from "react";
import { Panel } from "@/components/common/Panel";
import { deletionSummary } from "@/components/settings/data/deletion-summary";
import { EnvironmentSelect } from "@/components/settings/data/ExportsCard";
import { Field, formatInstant, ListNote, StatusBadge, StatusLine } from "@/components/settings/data/shared";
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
import { requestDeletion } from "@/lib/data/data-actions";
import { t, type MessageKey } from "@/lib/messages";
import { useIdempotencyKey } from "@/lib/use-idempotency-key";
import { DocsLink } from "@/components/common/DocsLink";
import { DOCS } from "@/lib/docs";

interface Draft {
  environment: string;
  from: string;
  to: string;
  eventName: string;
  propertyPath: string;
  propertyValue: string;
}

const EMPTY: Draft = { environment: "", from: "", to: "", eventName: "", propertyPath: "", propertyValue: "" };

/** The criteria of a draft, without the empty ones. */
export function criteriaOf(draft: Draft): Schemas["DeletionCriteria"] {
  const criteria: Schemas["DeletionCriteria"] = {};
  if (draft.environment) criteria.environment = draft.environment;
  if (draft.from) criteria.from = draft.from;
  if (draft.to) criteria.to = draft.to;
  if (draft.eventName.trim()) criteria.event_name = draft.eventName.trim();
  if (draft.propertyPath.trim()) criteria.property = { path: draft.propertyPath.trim(), value: draft.propertyValue };
  return criteria;
}

/** Why a draft cannot be sent, or undefined. */
function problemOf(draft: Draft, criteria: Schemas["DeletionCriteria"]): MessageKey | undefined {
  if (Object.keys(criteria).length === 0) return "dataDeletions.noCriteria";
  if (draft.from && draft.to && draft.from > draft.to) return "dataSettings.reversed";
  if (draft.propertyPath.trim() && !draft.propertyValue) return "dataDeletions.noValue";
  if (!draft.propertyPath.trim() && draft.propertyValue) return "dataDeletions.noPath";
  return undefined;
}

/**
 * Deletions of part of a site's data (docs/ARCHITECTURE.md section 9.2): owners and admins choose the events by
 * environment, dates, name and property, read what will be deleted, and confirm. Every member sees the deletions with
 * their state, the deadline and when they were completed. A deletion cannot be cancelled: its events are hidden within a
 * minute.
 */
export function DeletionsCard({
  siteId,
  today,
  environments,
  deletions,
  canManage,
}: {
  siteId: string;
  today: string;
  environments: string[];
  deletions: Schemas["DeletionRequest"][] | null;
  canManage: boolean;
}) {
  return (
    <Panel title={t("dataDeletions.title")}>
      <div className="flex flex-col gap-5 text-[13px]">
        <p className="text-muted-foreground">
          {t("dataDeletions.text")}{" "}
          <DocsLink path={DOCS.deletion} className="text-link underline underline-offset-2">
            {t("dataDeletions.docs")}
          </DocsLink>
        </p>
        {canManage && <DeletionForm siteId={siteId} today={today} environments={environments} />}
        <DeletionList deletions={deletions} />
      </div>
    </Panel>
  );
}

function DeletionForm({ siteId, today, environments }: { siteId: string; today: string; environments: string[] }) {
  const [draft, setDraft] = useState<Draft>(EMPTY);
  const [confirming, setConfirming] = useState(false);
  const [touched, setTouched] = useState(false);
  const [status, setStatus] = useState<{ ok: boolean; message: MessageKey } | null>(null);
  const [pending, startTransition] = useTransition();
  const idempotency = useIdempotencyKey();
  const criteria = criteriaOf(draft);
  const problem = problemOf(draft, criteria);
  const summary = deletionSummary(criteria);
  const set = (change: Partial<Draft>) => {
    setDraft((current) => ({ ...current, ...change }));
    setStatus(null);
  };

  function onSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setTouched(true);
    if (pending || problem) return;
    setConfirming(true);
  }

  function send() {
    const key = idempotency.keyFor({ siteId, criteria });
    startTransition(async () => {
      const result = await requestDeletion(siteId, criteria, key);
      setConfirming(false);
      if (result.ok) {
        idempotency.reset();
        setDraft(EMPTY);
        setTouched(false);
        setStatus({ ok: true, message: "dataDeletions.requested" });
        return;
      }
      if (!result.keepKey) idempotency.reset();
      setStatus({ ok: false, message: result.error });
    });
  }

  return (
    <form onSubmit={onSubmit} aria-label={t("dataDeletions.formLabel")} noValidate className="flex flex-col gap-3">
      <div className="grid grid-cols-1 gap-3 sm:grid-cols-3">
        <Field id="deletion-environment" label={t("dataSettings.environment")}>
          <EnvironmentSelect
            id="deletion-environment"
            value={draft.environment}
            onChange={(environment) => set({ environment })}
            environments={environments}
          />
        </Field>
        <Field id="deletion-from" label={t("dataDeletions.from")}>
          <Input id="deletion-from" type="date" max={today} value={draft.from} onChange={(e) => set({ from: e.target.value })} />
        </Field>
        <Field id="deletion-to" label={t("dataDeletions.to")}>
          <Input id="deletion-to" type="date" max={today} value={draft.to} onChange={(e) => set({ to: e.target.value })} />
        </Field>
      </div>
      <div className="grid grid-cols-1 gap-3 sm:grid-cols-3">
        <Field id="deletion-event" label={t("dataDeletions.eventName")}>
          <Input
            id="deletion-event"
            value={draft.eventName}
            maxLength={64}
            autoComplete="off"
            onChange={(e) => set({ eventName: e.target.value })}
          />
        </Field>
        <Field id="deletion-property" label={t("dataDeletions.propertyPath")}>
          <Input
            id="deletion-property"
            value={draft.propertyPath}
            placeholder="plan"
            autoComplete="off"
            onChange={(e) => set({ propertyPath: e.target.value })}
          />
        </Field>
        <Field id="deletion-value" label={t("dataDeletions.propertyValue")}>
          <Input
            id="deletion-value"
            value={draft.propertyValue}
            maxLength={1024}
            autoComplete="off"
            onChange={(e) => set({ propertyValue: e.target.value })}
          />
        </Field>
      </div>
      <p id="deletion-summary" className="rounded-lg bg-muted px-3 py-2" aria-live="polite">
        {Object.keys(criteria).length === 0 ? t("dataDeletions.chooseCriteria") : summary}
      </p>
      {touched && problem && (
        <p className="text-destructive" role="alert">
          {t(problem)}
        </p>
      )}
      <div>
        <Button type="submit" disabled={pending} className="h-9 bg-red-700 font-normal text-white hover:bg-red-800">
          {t("dataDeletions.create")}
        </Button>
      </div>
      <StatusLine status={status} />
      <Dialog
        open={confirming}
        onOpenChange={(open) => {
          if (pending && !open) return;
          setConfirming(open);
        }}
      >
        <DialogContent className="gap-5 p-6 sm:max-w-md">
          <DialogHeader>
            <DialogTitle className="text-base font-medium">{t("dataDeletions.confirmTitle")}</DialogTitle>
            <DialogDescription>{summary}</DialogDescription>
          </DialogHeader>
          <p className="text-[13px] text-muted-foreground">{t("dataDeletions.confirmText")}</p>
          <DialogFooter className="-mx-6 -mb-6 px-6">
            <DialogClose disabled={pending} render={<Button variant="outline" className="h-9 font-normal" />}>
              {t("common.cancel")}
            </DialogClose>
            <Button onClick={send} disabled={pending} className="h-9 bg-red-700 font-normal text-white hover:bg-red-800">
              {pending ? t("dataSettings.sending") : t("dataDeletions.confirm")}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </form>
  );
}

function DeletionList({ deletions }: { deletions: Schemas["DeletionRequest"][] | null }) {
  if (deletions === null) return <ListNote>{t("dataDeletions.loadFailed")}</ListNote>;
  if (deletions.length === 0) return <ListNote>{t("dataDeletions.empty")}</ListNote>;
  return (
    <ul className="divide-y divide-border" aria-label={t("dataDeletions.listLabel")}>
      {deletions.map((deletion) => (
        <li key={deletion.id} className="flex flex-wrap items-start gap-3 py-3">
          <div className="min-w-0 flex-1">
            <p>{deletion.criteria ? deletionSummary(deletion.criteria) : t("dataDeletions.summaryAll")}</p>
            <p className="text-muted-foreground">
              {t("dataDeletions.requestedAt", { time: formatInstant(deletion.requested_at) })}
            </p>
            <p className="text-muted-foreground">
              {deletion.completed_at
                ? t("dataDeletions.completedAt", { time: formatInstant(deletion.completed_at) })
                : deletion.status === "cancelled"
                  ? t("dataDeletions.cancelled")
                  : t("dataDeletions.deleteBy", { time: formatInstant(deletion.delete_by) })}
            </p>
          </div>
          <StatusBadge status={deletion.status} />
        </li>
      ))}
    </ul>
  );
}
