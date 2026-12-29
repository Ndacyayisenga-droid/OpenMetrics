"use client";

import type { Schemas } from "@openmetrics/api-client";
import { Download } from "lucide-react";
import { useState, useTransition, type FormEvent } from "react";
import { Panel } from "@/components/common/Panel";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { selectClass } from "@/components/websites/fields";
import { cancelExport, requestExport } from "@/lib/data/data-actions";
import { shiftDate } from "@/lib/data/dates";
import { formatLongDate, formatNumber, t, type MessageKey } from "@/lib/messages";
import { useIdempotencyKey } from "@/lib/use-idempotency-key";
import {
  Field,
  formatBytes,
  formatInstant,
  ListNote,
  primaryButton,
  StatusBadge,
  StatusLine,
} from "@/components/settings/data/shared";
import { DocsLink } from "@/components/common/DocsLink";
import { DOCS } from "@/lib/docs";

const OPEN: readonly string[] = ["queued", "running"];

/** Whether an export is still being written. */
export const exportIsOpen = (item: Schemas["Export"]) => OPEN.includes(item.status);

/**
 * Exports of a range of a site's raw events or sessions as CSV or Parquet (docs/ARCHITECTURE.md section 12), with
 * their status and a download link while it is valid. Owners and admins create and cancel them.
 */
export function ExportsCard({
  siteId,
  today,
  environments,
  exports,
  canManage,
}: {
  siteId: string;
  today: string;
  environments: string[];
  exports: Schemas["Export"][] | null;
  canManage: boolean;
}) {
  return (
    <Panel title={t("dataExports.title")}>
      <div className="flex flex-col gap-5 text-[13px]">
        <p className="text-muted-foreground">
          {t("dataExports.text")}{" "}
          <DocsLink path={DOCS.kept} className="text-link underline underline-offset-2">
            {t("dataExports.docs")}
          </DocsLink>
        </p>
        {canManage && <ExportForm siteId={siteId} today={today} environments={environments} />}
        <ExportList exports={exports} canManage={canManage} />
      </div>
    </Panel>
  );
}

function ExportForm({ siteId, today, environments }: { siteId: string; today: string; environments: string[] }) {
  const [dataset, setDataset] = useState<Schemas["ExportDataset"]>("events");
  const [format, setFormat] = useState<Schemas["ExportFormat"]>("csv");
  const [environment, setEnvironment] = useState("");
  const [from, setFrom] = useState(shiftDate(today, -29));
  const [to, setTo] = useState(today);
  const [status, setStatus] = useState<{ ok: boolean; message: MessageKey } | null>(null);
  const [pending, startTransition] = useTransition();
  const idempotency = useIdempotencyKey();
  const reversed = from > to;

  function onSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (pending || reversed) return;
    const body: Schemas["ExportCreate"] = { dataset, format, from, to, ...(environment ? { environment } : {}) };
    const key = idempotency.keyFor({ siteId, body });
    setStatus(null);
    startTransition(async () => {
      const result = await requestExport(siteId, body, key);
      if (result.ok) {
        idempotency.reset();
        setStatus({ ok: true, message: "dataExports.queued" });
        return;
      }
      if (!result.keepKey) idempotency.reset();
      setStatus({ ok: false, message: result.error });
    });
  }

  return (
    <form onSubmit={onSubmit} aria-label={t("dataExports.formLabel")} className="flex flex-col gap-3">
      <div className="grid grid-cols-1 gap-3 sm:grid-cols-3">
        <Field id="export-dataset" label={t("dataExports.dataset")}>
          <select
            id="export-dataset"
            value={dataset}
            onChange={(e) => setDataset(e.target.value as Schemas["ExportDataset"])}
            className={selectClass}
          >
            <option value="events">{t("dataExports.datasetEvents")}</option>
            <option value="sessions">{t("dataExports.datasetSessions")}</option>
          </select>
        </Field>
        <Field id="export-format" label={t("dataExports.format")}>
          <select
            id="export-format"
            value={format}
            onChange={(e) => setFormat(e.target.value as Schemas["ExportFormat"])}
            className={selectClass}
          >
            <option value="csv">{t("dataExports.formatCsv")}</option>
            <option value="parquet">{t("dataExports.formatParquet")}</option>
          </select>
        </Field>
        <Field id="export-environment" label={t("dataSettings.environment")}>
          <EnvironmentSelect id="export-environment" value={environment} onChange={setEnvironment} environments={environments} />
        </Field>
      </div>
      <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
        <Field id="export-from" label={t("dataSettings.from")}>
          <Input id="export-from" type="date" required value={from} max={today} onChange={(e) => setFrom(e.target.value)} />
        </Field>
        <Field id="export-to" label={t("dataSettings.to")}>
          <Input
            id="export-to"
            type="date"
            required
            value={to}
            max={today}
            aria-invalid={reversed || undefined}
            aria-describedby={reversed ? "export-to-error" : undefined}
            onChange={(e) => setTo(e.target.value)}
          />
          {reversed && (
            <p id="export-to-error" className="text-destructive">
              {t("dataSettings.reversed")}
            </p>
          )}
        </Field>
      </div>
      <div>
        <Button type="submit" disabled={pending || reversed} className={primaryButton}>
          {pending ? t("dataSettings.sending") : t("dataExports.create")}
        </Button>
      </div>
      <StatusLine status={status} />
    </form>
  );
}

/** "All environments" and the site's environments. */
export function EnvironmentSelect({
  id,
  value,
  onChange,
  environments,
  allLabel = t("dataSettings.allEnvironments"),
}: {
  id: string;
  value: string;
  onChange: (value: string) => void;
  environments: string[];
  allLabel?: string;
}) {
  return (
    <select id={id} value={value} onChange={(e) => onChange(e.target.value)} className={selectClass}>
      <option value="">{allLabel}</option>
      {environments.map((name) => (
        <option key={name} value={name}>
          {name}
        </option>
      ))}
    </select>
  );
}

function ExportList({ exports, canManage }: { exports: Schemas["Export"][] | null; canManage: boolean }) {
  if (exports === null) return <ListNote>{t("dataExports.loadFailed")}</ListNote>;
  if (exports.length === 0) return <ListNote>{t("dataExports.empty")}</ListNote>;
  return (
    <Table>
      <TableHeader>
        <TableRow>
          <TableHead>{t("dataExports.colData")}</TableHead>
          <TableHead>{t("dataExports.colDates")}</TableHead>
          <TableHead>{t("dataSettings.colStatus")}</TableHead>
          <TableHead>{t("dataSettings.colRequested")}</TableHead>
          <TableHead>
            <span className="sr-only">{t("dataSettings.colActions")}</span>
          </TableHead>
        </TableRow>
      </TableHeader>
      <TableBody>
        {exports.map((item) => (
          <ExportRow key={item.id} item={item} canManage={canManage} />
        ))}
      </TableBody>
    </Table>
  );
}

function ExportRow({ item, canManage }: { item: Schemas["Export"]; canManage: boolean }) {
  const [error, setError] = useState<MessageKey | null>(null);
  const [pending, startTransition] = useTransition();
  const idempotency = useIdempotencyKey();
  const open = exportIsOpen(item);
  const description = t("dataExports.description", {
    dataset: item.dataset === "events" ? t("dataExports.datasetEvents") : t("dataExports.datasetSessions"),
    format: item.format === "csv" ? t("dataExports.formatCsv") : t("dataExports.formatParquet"),
  });

  function cancel() {
    const key = idempotency.keyFor(item.id);
    setError(null);
    startTransition(async () => {
      const result = await cancelExport(item.id, key);
      if (result.ok) {
        idempotency.reset();
        return;
      }
      if (!result.keepKey) idempotency.reset();
      setError(result.error);
    });
  }

  return (
    <TableRow>
      <TableCell className="whitespace-normal">
        <p>{description}</p>
        <p className="text-muted-foreground">{item.environment ?? t("dataSettings.allEnvironments")}</p>
        {item.schedule_id && <p className="text-muted-foreground">{t("dataExports.fromSchedule")}</p>}
      </TableCell>
      <TableCell className="whitespace-normal">
        {t("dataSettings.dateRange", { from: formatLongDate(item.from), to: formatLongDate(item.to) })}
      </TableCell>
      <TableCell className="whitespace-normal">
        <StatusBadge status={item.status} />
        {item.status === "succeeded" && item.rows !== null && item.size_bytes !== null && (
          <p className="mt-1 text-muted-foreground">
            {t("dataExports.size", { rows: formatNumber(item.rows), size: formatBytes(item.size_bytes) })}
          </p>
        )}
        {item.error && (
          <p className="mt-1 text-destructive">
            {item.error === "too_large" ? t("dataExports.errorTooLarge") : t("dataExports.errorInternal")}
          </p>
        )}
      </TableCell>
      <TableCell className="whitespace-normal">{formatInstant(item.requested_at)}</TableCell>
      <TableCell className="whitespace-normal">
        <div className="flex flex-col items-start gap-1.5">
          {item.download_url && (
            <>
              <a href={item.download_url} className="inline-flex items-center gap-1 text-link hover:underline" download>
                <Download className="size-3.5" aria-hidden />
                {t("dataExports.download")}
                {" "}
                <span className="sr-only">{description}</span>
              </a>
              {item.download_expires_at && (
                <span className="text-xs text-muted-foreground">
                  {t("dataExports.linkValidUntil", { time: formatInstant(item.download_expires_at) })}
                </span>
              )}
            </>
          )}
          {canManage && (open || item.status === "succeeded") && (
            <Button variant="outline" className="h-8 font-normal" disabled={pending} onClick={cancel}>
              {open ? t("dataExports.cancel") : t("dataExports.deleteFile")}
              {" "}
              <span className="sr-only">{description}</span>
            </Button>
          )}
          {error && <p className="text-destructive" role="alert">{t(error)}</p>}
        </div>
      </TableCell>
    </TableRow>
  );
}
