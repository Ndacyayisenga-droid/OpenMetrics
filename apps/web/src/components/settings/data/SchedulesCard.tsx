"use client";

import type { Schemas } from "@openmetrics/api-client";
import { useState, useTransition, type FormEvent } from "react";
import { Panel } from "@/components/common/Panel";
import { EnvironmentSelect } from "@/components/settings/data/ExportsCard";
import { Field, formatInstant, ListNote, primaryButton, StatusLine } from "@/components/settings/data/shared";
import { Button } from "@/components/ui/button";
import { selectClass } from "@/components/websites/fields";
import { deleteExportSchedule, scheduleExport } from "@/lib/data/data-actions";
import { t, type MessageKey } from "@/lib/messages";
import { useIdempotencyKey } from "@/lib/use-idempotency-key";

const FREQUENCIES: { value: Schemas["ExportFrequency"]; label: MessageKey }[] = [
  { value: "daily", label: "dataSchedules.daily" },
  { value: "weekly", label: "dataSchedules.weekly" },
  { value: "monthly", label: "dataSchedules.monthly" },
];

const frequencyLabel = (frequency: string) =>
  t(FREQUENCIES.find((entry) => entry.value === frequency)?.label ?? "dataSchedules.daily");

/**
 * Recurring exports: the previous day, week or month, created after each period ends. Owners and admins add and stop
 * them; every member sees them.
 */
export function SchedulesCard({
  siteId,
  environments,
  schedules,
  canManage,
}: {
  siteId: string;
  environments: string[];
  schedules: Schemas["ExportSchedule"][] | null;
  canManage: boolean;
}) {
  return (
    <Panel title={t("dataSchedules.title")}>
      <div className="flex flex-col gap-5 text-[13px]">
        <p className="text-muted-foreground">{t("dataSchedules.text")}</p>
        {canManage && <ScheduleForm siteId={siteId} environments={environments} />}
        {schedules === null ? (
          <ListNote>{t("dataSchedules.loadFailed")}</ListNote>
        ) : schedules.length === 0 ? (
          <ListNote>{t("dataSchedules.empty")}</ListNote>
        ) : (
          <ul className="divide-y divide-border" aria-label={t("dataSchedules.listLabel")}>
            {schedules.map((schedule) => (
              <ScheduleRow key={schedule.id} schedule={schedule} canManage={canManage} />
            ))}
          </ul>
        )}
      </div>
    </Panel>
  );
}

function ScheduleForm({ siteId, environments }: { siteId: string; environments: string[] }) {
  const [dataset, setDataset] = useState<Schemas["ExportDataset"]>("events");
  const [format, setFormat] = useState<Schemas["ExportFormat"]>("csv");
  const [environment, setEnvironment] = useState("");
  const [frequency, setFrequency] = useState<Schemas["ExportFrequency"]>("weekly");
  const [status, setStatus] = useState<{ ok: boolean; message: MessageKey } | null>(null);
  const [pending, startTransition] = useTransition();
  const idempotency = useIdempotencyKey();

  function onSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (pending) return;
    const body: Schemas["ExportScheduleCreate"] = { dataset, format, frequency, ...(environment ? { environment } : {}) };
    const key = idempotency.keyFor({ siteId, body });
    setStatus(null);
    startTransition(async () => {
      const result = await scheduleExport(siteId, body, key);
      if (result.ok) {
        idempotency.reset();
        setStatus({ ok: true, message: "dataSchedules.created" });
        return;
      }
      if (!result.keepKey) idempotency.reset();
      setStatus({ ok: false, message: result.error });
    });
  }

  return (
    <form onSubmit={onSubmit} aria-label={t("dataSchedules.formLabel")} className="flex flex-col gap-3">
      <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
        <Field id="schedule-frequency" label={t("dataSchedules.frequency")}>
          <select
            id="schedule-frequency"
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
        <Field id="schedule-environment" label={t("dataSettings.environment")}>
          <EnvironmentSelect
            id="schedule-environment"
            value={environment}
            onChange={setEnvironment}
            environments={environments}
          />
        </Field>
        <Field id="schedule-dataset" label={t("dataExports.dataset")}>
          <select
            id="schedule-dataset"
            value={dataset}
            onChange={(e) => setDataset(e.target.value as Schemas["ExportDataset"])}
            className={selectClass}
          >
            <option value="events">{t("dataExports.datasetEvents")}</option>
            <option value="sessions">{t("dataExports.datasetSessions")}</option>
          </select>
        </Field>
        <Field id="schedule-format" label={t("dataExports.format")}>
          <select
            id="schedule-format"
            value={format}
            onChange={(e) => setFormat(e.target.value as Schemas["ExportFormat"])}
            className={selectClass}
          >
            <option value="csv">{t("dataExports.formatCsv")}</option>
            <option value="parquet">{t("dataExports.formatParquet")}</option>
          </select>
        </Field>
      </div>
      <div>
        <Button type="submit" disabled={pending} className={primaryButton}>
          {pending ? t("dataSettings.sending") : t("dataSchedules.create")}
        </Button>
      </div>
      <StatusLine status={status} />
    </form>
  );
}

function ScheduleRow({ schedule, canManage }: { schedule: Schemas["ExportSchedule"]; canManage: boolean }) {
  const [error, setError] = useState<MessageKey | null>(null);
  const [pending, startTransition] = useTransition();
  const idempotency = useIdempotencyKey();
  const description = t("dataSchedules.description", {
    frequency: frequencyLabel(schedule.frequency),
    dataset: schedule.dataset === "events" ? t("dataExports.datasetEvents") : t("dataExports.datasetSessions"),
    format: schedule.format === "csv" ? t("dataExports.formatCsv") : t("dataExports.formatParquet"),
    environment: schedule.environment ?? t("dataSettings.allEnvironments"),
  });

  function remove() {
    const key = idempotency.keyFor(schedule.id);
    setError(null);
    startTransition(async () => {
      const result = await deleteExportSchedule(schedule.id, key);
      if (result.ok) {
        idempotency.reset();
        return;
      }
      if (!result.keepKey) idempotency.reset();
      setError(result.error);
    });
  }

  return (
    <li className="flex flex-wrap items-center gap-3 py-3">
      <div className="min-w-0 flex-1">
        <p>{description}</p>
        <p className="text-muted-foreground">{t("dataSchedules.nextRun", { time: formatInstant(schedule.next_run_at) })}</p>
        {error && (
          <p className="text-destructive" role="alert">
            {t(error)}
          </p>
        )}
      </div>
      {canManage && (
        <Button variant="outline" className="h-8 font-normal" disabled={pending} onClick={remove}>
          {t("dataSchedules.delete")}
          {" "}
          <span className="sr-only">{description}</span>
        </Button>
      )}
    </li>
  );
}
