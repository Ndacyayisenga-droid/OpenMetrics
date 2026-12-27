"use client";

import type { Schemas } from "@openmetrics/api-client";
import { useId, useState, useTransition, type FormEvent } from "react";
import { Panel } from "@/components/common/Panel";
import { Field, formatInstant, ListNote, primaryButton, StatusLine } from "@/components/settings/data/shared";
import { Button } from "@/components/ui/button";
import { selectClass } from "@/components/websites/fields";
import { deleteReportSchedule, saveReportSchedule } from "@/lib/data/report-schedule-actions";
import { t, type MessageKey } from "@/lib/messages";
import { useIdempotencyKey } from "@/lib/use-idempotency-key";
import { cn } from "@/lib/utils";

/** A site has at most this many schedules, and a schedule this many recipients (contracts/openapi.yaml). */
export const MAX_SCHEDULES = 20;
export const MAX_RECIPIENTS = 10;

const STANDARD: { value: Schemas["StandardReport"]; label: MessageKey }[] = [
  { value: "overview", label: "reportsPage.tabOverview" },
  { value: "acquisition", label: "reportsPage.tabAcquisition" },
  { value: "engagement", label: "reportsPage.tabEngagement" },
  { value: "locations", label: "reportsPage.tabLocations" },
  { value: "conversions", label: "reportsPage.tabConversions" },
];

const FREQUENCIES: { value: Schemas["ExportFrequency"]; label: MessageKey }[] = [
  { value: "daily", label: "reportSchedules.daily" },
  { value: "weekly", label: "reportSchedules.weekly" },
  { value: "monthly", label: "reportSchedules.monthly" },
];

const RECIPIENT_STATUS: Record<Schemas["ReportRecipient"]["status"], { label: MessageKey; className: string }> = {
  active: { label: "reportSchedules.statusActive", className: "border-emerald-200 bg-emerald-50 text-emerald-800" },
  pending: { label: "reportSchedules.statusPending", className: "border-amber-200 bg-amber-50 text-amber-900" },
  unsubscribed: { label: "reportSchedules.statusUnsubscribed", className: "border-border bg-muted text-muted-foreground" },
};

/** A standard report is chosen as `standard:<tab>`, a custom one as `custom:<id>`. */
type ReportChoice = `standard:${string}` | `custom:${string}`;

const choiceOf = (schedule: Schemas["ReportSchedule"]): ReportChoice =>
  schedule.report_id ? `custom:${schedule.report_id}` : `standard:${schedule.standard_report ?? "overview"}`;

const frequencyLabel = (frequency: string) =>
  t(FREQUENCIES.find((entry) => entry.value === frequency)?.label ?? "reportSchedules.weekly");

/** One mailbox without a display name; the backend checks it again. */
const EMAIL = /^[^\s@<>,;"]+@[^\s@<>,;"]+\.[^\s@<>,;"]+$/;

/**
 * The addresses of the recipients field: separated by commas, semicolons, spaces or new lines, each once (case
 * ignored), or the reason they cannot be sent.
 */
export function parseRecipients(text: string): { ok: true; emails: string[] } | { ok: false; error: MessageKey } {
  const emails: string[] = [];
  const seen = new Set<string>();
  for (const part of text.split(/[\s,;]+/)) {
    if (!part) continue;
    if (!EMAIL.test(part) || part.length > 254) return { ok: false, error: "reportSchedules.recipientsInvalid" };
    if (seen.has(part.toLowerCase())) continue;
    seen.add(part.toLowerCase());
    emails.push(part);
  }
  if (emails.length === 0) return { ok: false, error: "reportSchedules.recipientsRequired" };
  if (emails.length > MAX_RECIPIENTS) return { ok: false, error: "reportSchedules.recipientsTooMany" };
  return { ok: true, emails };
}

/**
 * Reports → Email reports: a standard or custom report emailed daily, weekly or monthly, after each period ends in the
 * site's timezone. Owners and admins see and change the schedules; addresses that are not members of the organization
 * confirm by email before they get a report, and every email has an unsubscribe link.
 */
export function EmailReports({
  siteId,
  schedules,
  reports,
}: {
  siteId: string;
  /** The site's schedules; `null` when they could not be loaded. */
  schedules: readonly Schemas["ReportSchedule"][] | null;
  /** The site's custom reports, which can be emailed too. */
  reports: readonly Schemas["Report"][];
}) {
  const [editing, setEditing] = useState<Schemas["ReportSchedule"] | null>(null);
  const full = (schedules?.length ?? 0) >= MAX_SCHEDULES;
  return (
    <Panel title={t("reportSchedules.title")}>
      <div className="flex flex-col gap-5 text-[13px]">
        <p className="text-muted-foreground">{t("reportSchedules.text")}</p>
        {editing || !full ? (
          <ScheduleForm
            key={editing?.id ?? "new"}
            siteId={siteId}
            reports={reports}
            editing={editing}
            onDone={() => setEditing(null)}
          />
        ) : (
          <ListNote>{t("reportSchedules.limit")}</ListNote>
        )}
        {schedules === null ? (
          <ListNote>{t("reportSchedules.loadFailed")}</ListNote>
        ) : schedules.length === 0 ? (
          <ListNote>{t("reportSchedules.empty")}</ListNote>
        ) : (
          <ul className="divide-y divide-border" aria-label={t("reportSchedules.listLabel")}>
            {schedules.map((schedule) => (
              <ScheduleRow
                key={schedule.id}
                siteId={siteId}
                schedule={schedule}
                editing={editing?.id === schedule.id}
                onEdit={() => setEditing(schedule)}
              />
            ))}
          </ul>
        )}
      </div>
    </Panel>
  );
}

function ScheduleForm({
  siteId,
  reports,
  editing,
  onDone,
}: {
  siteId: string;
  reports: readonly Schemas["Report"][];
  editing: Schemas["ReportSchedule"] | null;
  onDone: () => void;
}) {
  const id = useId();
  const [choice, setChoice] = useState<ReportChoice>(editing ? choiceOf(editing) : "standard:overview");
  const [frequency, setFrequency] = useState<Schemas["ExportFrequency"]>(editing?.frequency ?? "weekly");
  const [recipients, setRecipients] = useState(editing?.recipients.map(({ email }) => email).join("\n") ?? "");
  const [recipientsInvalid, setRecipientsInvalid] = useState(false);
  const [status, setStatus] = useState<{ ok: boolean; message: MessageKey } | null>(null);
  const [pending, startTransition] = useTransition();
  const idempotency = useIdempotencyKey();
  const customGone = choice.startsWith("custom:") && !reports.some((report) => `custom:${report.id}` === choice);

  function onSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (pending) return;
    const parsed = parseRecipients(recipients);
    if (!parsed.ok) {
      setRecipientsInvalid(true);
      setStatus({ ok: false, message: parsed.error });
      return;
    }
    const [kind, value] = choice.split(":") as ["standard" | "custom", string];
    const body: Schemas["ReportScheduleInput"] = {
      standard_report: kind === "standard" ? (value as Schemas["StandardReport"]) : null,
      report_id: kind === "custom" ? value : null,
      frequency,
      recipients: parsed.emails,
    };
    const key = idempotency.keyFor({ siteId, id: editing?.id ?? null, body });
    setRecipientsInvalid(false);
    setStatus(null);
    startTransition(async () => {
      const result = await saveReportSchedule(siteId, editing?.id ?? null, body, key);
      if (result.ok) {
        idempotency.reset();
        if (editing) {
          onDone();
          return;
        }
        setRecipients("");
        setStatus({ ok: true, message: "reportSchedules.created" });
        return;
      }
      if (!result.keepKey) idempotency.reset();
      setRecipientsInvalid(result.recipientsField === true);
      setStatus({ ok: false, message: result.error });
    });
  }

  const recipientsId = `${id}-recipients`;
  return (
    <form
      onSubmit={onSubmit}
      aria-label={t(editing ? "reportSchedules.editLabel" : "reportSchedules.formLabel")}
      className="flex flex-col gap-3"
      noValidate
    >
      <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
        <Field id={`${id}-report`} label={t("reportSchedules.report")}>
          <select
            id={`${id}-report`}
            value={choice}
            onChange={(e) => setChoice(e.target.value as ReportChoice)}
            className={selectClass}
          >
            <optgroup label={t("reportSchedules.standardReports")}>
              {STANDARD.map((entry) => (
                <option key={entry.value} value={`standard:${entry.value}`}>
                  {t(entry.label)}
                </option>
              ))}
            </optgroup>
            {(reports.length > 0 || customGone) && (
              <optgroup label={t("reportSchedules.customReports")}>
                {customGone && editing && <option value={choice}>{editing.report_name}</option>}
                {reports.map((report) => (
                  <option key={report.id} value={`custom:${report.id}`}>
                    {report.name}
                  </option>
                ))}
              </optgroup>
            )}
          </select>
        </Field>
        <Field id={`${id}-frequency`} label={t("reportSchedules.frequency")}>
          <select
            id={`${id}-frequency`}
            value={frequency}
            onChange={(e) => setFrequency(e.target.value as Schemas["ExportFrequency"])}
            className={selectClass}
          >
            {FREQUENCIES.map((entry) => (
              <option key={entry.value} value={entry.value}>
                {t(entry.label)}
              </option>
            ))}
          </select>
        </Field>
      </div>
      <Field id={recipientsId} label={t("reportSchedules.recipients")} hint={t("reportSchedules.recipientsHint")}>
        <textarea
          id={recipientsId}
          value={recipients}
          onChange={(e) => setRecipients(e.target.value)}
          rows={3}
          aria-invalid={recipientsInvalid || undefined}
          aria-describedby={`${recipientsId}-hint`}
          autoComplete="off"
          spellCheck={false}
          className={cn(
            "min-h-20 w-full rounded-md border border-input bg-transparent px-3 py-2 text-sm shadow-xs outline-none",
            "focus-visible:border-ring focus-visible:ring-[3px] focus-visible:ring-ring/50",
            "aria-invalid:border-destructive aria-invalid:ring-destructive/20",
          )}
        />
      </Field>
      <div className="flex flex-wrap gap-2">
        <Button type="submit" disabled={pending} className={primaryButton}>
          {pending ? t("dataSettings.sending") : t(editing ? "reportSchedules.save" : "reportSchedules.create")}
        </Button>
        {editing && (
          <Button type="button" variant="outline" className="h-9 font-normal" onClick={onDone} disabled={pending}>
            {t("reportSchedules.cancel")}
          </Button>
        )}
      </div>
      <StatusLine status={status} />
    </form>
  );
}

function ScheduleRow({
  siteId,
  schedule,
  editing,
  onEdit,
}: {
  siteId: string;
  schedule: Schemas["ReportSchedule"];
  editing: boolean;
  onEdit: () => void;
}) {
  const [error, setError] = useState<MessageKey | null>(null);
  const [pending, startTransition] = useTransition();
  const idempotency = useIdempotencyKey();
  const description = t("reportSchedules.description", {
    report: schedule.report_name,
    frequency: frequencyLabel(schedule.frequency),
  });

  function remove() {
    const key = idempotency.keyFor(schedule.id);
    setError(null);
    startTransition(async () => {
      const result = await deleteReportSchedule(siteId, schedule.id, key);
      if (result.ok) {
        idempotency.reset();
        return;
      }
      if (!result.keepKey) idempotency.reset();
      setError(result.error);
    });
  }

  return (
    <li className="flex flex-wrap items-start gap-3 py-3">
      <div className="min-w-0 flex-1">
        <p>{description}</p>
        <p className="text-muted-foreground">
          {t("reportSchedules.nextRun", { time: formatInstant(schedule.next_run_at) })}
          {schedule.last_sent_at && <> · {t("reportSchedules.lastSent", { time: formatInstant(schedule.last_sent_at) })}</>}
        </p>
        <ul className="mt-2 flex flex-wrap gap-2" aria-label={t("reportSchedules.recipientsOf", { report: description })}>
          {schedule.recipients.map((recipient) => (
            <li key={recipient.email} className="inline-flex items-center gap-1.5">
              <span className="font-mono text-[12px]">{recipient.email}</span>
              <span
                className={cn(
                  "inline-flex items-center rounded-full border px-2 py-0.5 text-xs whitespace-nowrap",
                  RECIPIENT_STATUS[recipient.status].className,
                )}
              >
                {t(RECIPIENT_STATUS[recipient.status].label)}
              </span>
            </li>
          ))}
        </ul>
        {error && (
          <p className="mt-1 text-destructive" role="alert">
            {t(error)}
          </p>
        )}
      </div>
      <div className="flex gap-2">
        <Button variant="outline" className="h-8 font-normal" disabled={pending || editing} onClick={onEdit}>
          {t("reportSchedules.edit")} <span className="sr-only">{description}</span>
        </Button>
        <Button variant="outline" className="h-8 font-normal" disabled={pending} onClick={remove}>
          {t("reportSchedules.delete")} <span className="sr-only">{description}</span>
        </Button>
      </div>
    </li>
  );
}
