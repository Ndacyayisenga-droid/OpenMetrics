"use client";

import type { Schemas } from "@openmetrics/api-client";
import { useRef, useState, useTransition, type ChangeEvent, type FormEvent } from "react";
import { Panel } from "@/components/common/Panel";
import { EnvironmentSelect } from "@/components/settings/data/ExportsCard";
import {
  PREVIEW_BYTES,
  previewImport,
  type CsvPreview,
  type Ga4Preview,
  type ImportPreview,
} from "@/components/settings/data/import-preview";
import { Field, formatBytes, formatInstant, ListNote, primaryButton, StatusBadge, StatusLine } from "@/components/settings/data/shared";
import { Button } from "@/components/ui/button";
import { Progress } from "@/components/ui/progress";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { selectClass } from "@/components/websites/fields";
import { cancelImport, createImport, startImport } from "@/lib/data/data-actions";
import { formatLongDate, formatNumber, t, type MessageKey } from "@/lib/messages";
import { useIdempotencyKey } from "@/lib/use-idempotency-key";

/** The largest file the API accepts (ImportCreate.size_bytes). */
export const MAX_IMPORT_BYTES = 536_870_912;

const OPEN: readonly string[] = ["queued", "running"];

/** Whether an import is waiting for the import job or being read. */
export const importIsOpen = (item: Schemas["Import"]) => OPEN.includes(item.status);

/** Uploads a file with one `PUT` to a presigned link, reporting progress from 0 to 100. */
export function uploadFile(url: string, file: Blob, onProgress: (percent: number) => void): Promise<void> {
  return new Promise((resolve, reject) => {
    const request = new XMLHttpRequest();
    request.open("PUT", url);
    request.upload.onprogress = (event) => {
      if (event.lengthComputable) onProgress(Math.round((event.loaded / event.total) * 100));
    };
    request.onload = () =>
      request.status >= 200 && request.status < 300 ? resolve() : reject(new Error(`Upload answered ${request.status}`));
    request.onerror = () => reject(new Error("Upload failed"));
    request.send(file);
  });
}

/**
 * Imports of Google Analytics 4 exports and CSV files (docs/ARCHITECTURE.md section 12): the browser previews the file,
 * uploads it straight to the object storage, and the import job checks and adds every row, or none. Owners and admins
 * import; every member sees the imports with their progress and row errors.
 */
export function ImportsCard({
  siteId,
  environments,
  imports,
  canManage,
}: {
  siteId: string;
  environments: string[];
  imports: Schemas["Import"][] | null;
  canManage: boolean;
}) {
  return (
    <Panel title={t("dataImports.title")}>
      <div className="flex flex-col gap-5 text-[13px]">
        <p className="text-muted-foreground">{t("dataImports.text")}</p>
        {canManage && <ImportForm siteId={siteId} environments={environments} />}
        <ImportList imports={imports} canManage={canManage} />
      </div>
    </Panel>
  );
}

type Stage = { name: "idle" } | { name: "uploading"; percent: number } | { name: "starting" };

function ImportForm({ siteId, environments }: { siteId: string; environments: string[] }) {
  const [source, setSource] = useState<Schemas["ImportSource"]>("csv");
  const [environment, setEnvironment] = useState("");
  const [file, setFile] = useState<File | null>(null);
  const [preview, setPreview] = useState<ImportPreview | null>(null);
  const [stage, setStage] = useState<Stage>({ name: "idle" });
  const [status, setStatus] = useState<{ ok: boolean; message: MessageKey } | null>(null);
  const [, startTransition] = useTransition();
  const fileInput = useRef<HTMLInputElement>(null);
  const createKey = useIdempotencyKey();
  const startKey = useIdempotencyKey();
  const busy = stage.name !== "idle";
  const tooLarge = file !== null && file.size > MAX_IMPORT_BYTES;
  const blocked = !file || tooLarge || !preview || preview.problems.length > 0;

  async function read(chosen: File | null, format: Schemas["ImportSource"]) {
    setPreview(null);
    if (!chosen) return;
    const text = await chosen.slice(0, PREVIEW_BYTES).text();
    setPreview(previewImport(format, text, chosen.size <= PREVIEW_BYTES));
  }

  function onFile(event: ChangeEvent<HTMLInputElement>) {
    const chosen = event.target.files?.[0] ?? null;
    setFile(chosen);
    setStatus(null);
    void read(chosen, source);
  }

  function onSource(value: Schemas["ImportSource"]) {
    setSource(value);
    setStatus(null);
    void read(file, value);
  }

  function onSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (busy || blocked || !file) return;
    const body: Schemas["ImportCreate"] = {
      source,
      file_name: file.name.slice(0, 255) || "import",
      size_bytes: file.size,
      ...(environment ? { environment } : {}),
    };
    setStatus(null);
    setStage({ name: "uploading", percent: 0 });
    startTransition(async () => {
      const created = await createImport(siteId, body, createKey.keyFor({ siteId, body, file: file.lastModified }));
      if (!created.ok) {
        if (!created.keepKey) createKey.reset();
        setStage({ name: "idle" });
        setStatus({ ok: false, message: created.error });
        return;
      }
      createKey.reset();
      try {
        await uploadFile(created.value.uploadUrl, file, (percent) => setStage({ name: "uploading", percent }));
      } catch {
        setStage({ name: "idle" });
        setStatus({ ok: false, message: "dataImports.uploadFailed" });
        return;
      }
      setStage({ name: "starting" });
      const started = await startImport(created.value.importId, startKey.keyFor(created.value.importId));
      setStage({ name: "idle" });
      if (!started.ok) {
        if (!started.keepKey) startKey.reset();
        setStatus({ ok: false, message: started.error });
        return;
      }
      startKey.reset();
      setFile(null);
      setPreview(null);
      if (fileInput.current) fileInput.current.value = "";
      setStatus({ ok: true, message: "dataImports.started" });
    });
  }

  return (
    <form onSubmit={onSubmit} aria-label={t("dataImports.formLabel")} className="flex flex-col gap-3">
      <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
        <Field id="import-source" label={t("dataImports.source")}>
          <select
            id="import-source"
            value={source}
            disabled={busy}
            onChange={(e) => onSource(e.target.value as Schemas["ImportSource"])}
            className={selectClass}
          >
            <option value="csv">{t("dataImports.sourceCsv")}</option>
            <option value="ga4">{t("dataImports.sourceGa4")}</option>
          </select>
        </Field>
        <Field id="import-environment" label={t("dataImports.environment")}>
          <EnvironmentSelect
            id="import-environment"
            value={environment}
            onChange={setEnvironment}
            environments={environments.filter((name) => name !== "production")}
            allLabel="production"
          />
        </Field>
      </div>
      <Field
        id="import-file"
        label={t("dataImports.file")}
        hint={source === "csv" ? t("dataImports.fileHintCsv") : t("dataImports.fileHintGa4")}
      >
        <input
          ref={fileInput}
          id="import-file"
          type="file"
          accept={source === "csv" ? ".csv,text/csv" : ".json,.jsonl,.ndjson,application/json"}
          disabled={busy}
          onChange={onFile}
          aria-describedby={tooLarge ? "import-file-hint import-file-error" : "import-file-hint"}
          aria-invalid={tooLarge || undefined}
          className="text-sm file:mr-3 file:h-9 file:rounded-lg file:border file:border-input file:bg-transparent file:px-3 file:text-sm"
        />
        {tooLarge && (
          <p id="import-file-error" className="text-destructive">
            {t("dataImports.tooLarge", { size: formatBytes(MAX_IMPORT_BYTES) })}
          </p>
        )}
      </Field>
      {file && preview && <PreviewSection file={file} preview={preview} />}
      {stage.name === "uploading" && (
        <Progress value={stage.percent} aria-label={t("dataImports.uploading")} className="max-w-md">
          <span className="text-[13px]">{t("dataImports.uploadProgress", { percent: stage.percent })}</span>
        </Progress>
      )}
      <div>
        <Button type="submit" disabled={busy || blocked} className={primaryButton}>
          {stage.name === "starting"
            ? t("dataImports.starting")
            : stage.name === "uploading"
              ? t("dataImports.uploading")
              : t("dataImports.create")}
        </Button>
      </div>
      <StatusLine status={status} />
    </form>
  );
}

function PreviewSection({ file, preview }: { file: File; preview: ImportPreview }) {
  return (
    <section aria-labelledby="import-preview-title" className="flex flex-col gap-2 rounded-lg border border-border p-3">
      <h3 id="import-preview-title" className="font-medium">
        {t("dataImports.previewTitle", { name: file.name, size: formatBytes(file.size) })}
      </h3>
      {preview.problems.length > 0 && (
        <ul className="list-disc pl-5 text-destructive">
          {preview.problems.map((problem) => (
            <li key={problem}>
              {t(problem, {
                columns: preview.source === "csv" ? problemColumns(preview, problem) : "",
                rows: preview.source === "ga4" ? preview.invalidRows.join(", ") : "",
              })}
            </li>
          ))}
        </ul>
      )}
      {preview.source === "csv" ? <CsvPreviewTable preview={preview} /> : <Ga4PreviewTable preview={preview} />}
    </section>
  );
}

function problemColumns(preview: CsvPreview, problem: MessageKey): string {
  if (problem === "dataImports.previewMissingColumns") return preview.missing.join(", ");
  const status = problem === "dataImports.previewUnknownColumns" ? "unknown" : "duplicate";
  return preview.columns
    .filter((column) => column.status === status)
    .map((column) => column.name)
    .join(", ");
}

const COLUMN_STATUS: Record<CsvPreview["columns"][number]["status"], MessageKey> = {
  required: "dataImports.columnRequired",
  optional: "dataImports.columnOptional",
  unknown: "dataImports.columnUnknown",
  duplicate: "dataImports.columnDuplicate",
};

function CsvPreviewTable({ preview }: { preview: CsvPreview }) {
  if (preview.columns.length === 0) return null;
  return (
    <div className="overflow-x-auto">
      <Table>
        <caption className="sr-only">{t("dataImports.previewCaption")}</caption>
        <TableHeader>
          <TableRow>
            {preview.columns.map((column, index) => (
              <TableHead key={index} className="align-top">
                <span className="block font-mono">{column.name}</span>
                <span
                  className={
                    column.status === "unknown" || column.status === "duplicate"
                      ? "block text-xs font-normal text-destructive"
                      : "block text-xs font-normal text-muted-foreground"
                  }
                >
                  {t(COLUMN_STATUS[column.status])}
                </span>
              </TableHead>
            ))}
          </TableRow>
        </TableHeader>
        <TableBody>
          {preview.rows.map((row, rowIndex) => (
            <TableRow key={rowIndex}>
              {preview.columns.map((_, index) => (
                <TableCell key={index} className="max-w-48 truncate font-mono text-xs">
                  {row[index] ?? ""}
                </TableCell>
              ))}
            </TableRow>
          ))}
        </TableBody>
      </Table>
    </div>
  );
}

function Ga4PreviewTable({ preview }: { preview: Ga4Preview }) {
  if (preview.rows.length === 0) return null;
  return (
    <div className="overflow-x-auto">
      <Table>
        <caption className="sr-only">{t("dataImports.previewCaption")}</caption>
        <TableHeader>
          <TableRow>
            <TableHead>{t("dataImports.ga4Name")}</TableHead>
            <TableHead>{t("dataImports.ga4Time")}</TableHead>
            <TableHead>{t("dataImports.ga4Url")}</TableHead>
            <TableHead>{t("dataImports.ga4Outcome")}</TableHead>
          </TableRow>
        </TableHeader>
        <TableBody>
          {preview.rows.map((row, index) => (
            <TableRow key={index}>
              <TableCell className="font-mono text-xs">{row.name}</TableCell>
              <TableCell className="text-xs">{row.time ? formatInstant(row.time) : ""}</TableCell>
              <TableCell className="max-w-64 truncate font-mono text-xs">{row.url}</TableCell>
              <TableCell className="text-xs">{row.skipped ? t("dataImports.ga4Skipped") : t("dataImports.ga4Imported")}</TableCell>
            </TableRow>
          ))}
        </TableBody>
      </Table>
    </div>
  );
}

function ImportList({ imports, canManage }: { imports: Schemas["Import"][] | null; canManage: boolean }) {
  if (imports === null) return <ListNote>{t("dataImports.loadFailed")}</ListNote>;
  if (imports.length === 0) return <ListNote>{t("dataImports.empty")}</ListNote>;
  return (
    <ul className="divide-y divide-border" aria-label={t("dataImports.listLabel")}>
      {imports.map((item) => (
        <ImportRow key={item.id} item={item} canManage={canManage} />
      ))}
    </ul>
  );
}

function ImportRow({ item, canManage }: { item: Schemas["Import"]; canManage: boolean }) {
  const [error, setError] = useState<MessageKey | null>(null);
  const [pending, startTransition] = useTransition();
  const idempotency = useIdempotencyKey();
  const cancellable = item.status === "awaiting_upload" || item.status === "queued";

  function cancel() {
    const key = idempotency.keyFor(item.id);
    setError(null);
    startTransition(async () => {
      const result = await cancelImport(item.id, key);
      if (result.ok) {
        idempotency.reset();
        return;
      }
      if (!result.keepKey) idempotency.reset();
      setError(result.error);
    });
  }

  return (
    <li className="flex flex-col gap-2 py-3">
      <div className="flex flex-wrap items-start gap-3">
        <div className="min-w-0 flex-1">
          <p className="truncate font-medium">{item.file_name}</p>
          <p className="text-muted-foreground">
            {t("dataImports.details", {
              source: item.source === "csv" ? t("dataImports.sourceCsv") : t("dataImports.sourceGa4"),
              environment: item.environment,
              size: formatBytes(item.size_bytes),
              time: formatInstant(item.created_at),
            })}
          </p>
        </div>
        <StatusBadge status={item.status} />
        {canManage && cancellable && (
          <Button variant="outline" className="h-8 font-normal" disabled={pending} onClick={cancel}>
            {t("dataImports.cancel")}
            {" "}
            <span className="sr-only">{item.file_name}</span>
          </Button>
        )}
      </div>
      {item.status === "running" && item.rows !== null && (
        <p className="text-muted-foreground">{t("dataImports.rowsRead", { rows: formatNumber(item.rows) })}</p>
      )}
      {item.status === "succeeded" && item.imported_rows !== null && (
        <p>
          {item.first_date && item.last_date
            ? t("dataImports.importedRange", {
                rows: formatNumber(item.imported_rows),
                from: formatLongDate(item.first_date),
                to: formatLongDate(item.last_date),
              })
            : t("dataImports.imported", { rows: formatNumber(item.imported_rows) })}
        </p>
      )}
      {item.error_detail && <p className="text-destructive">{item.error_detail}</p>}
      {item.row_errors.length > 0 && (
        <details className="rounded-lg border border-border px-3 py-2">
          <summary className="cursor-pointer">
            {t("dataImports.rowErrors", { count: formatNumber(item.row_error_count) })}
          </summary>
          <ul className="mt-2 flex flex-col gap-1">
            {item.row_errors.map((rowError) => (
              <li key={`${rowError.row}-${rowError.field ?? ""}`}>
                <span className="font-medium">{t("dataImports.rowErrorRow", { row: formatNumber(rowError.row) })}</span>
                {rowError.field && <span className="font-mono"> {rowError.field}</span>}
                {": "}
                {rowError.message}
              </li>
            ))}
          </ul>
          {item.row_error_count > item.row_errors.length && (
            <p className="mt-2 text-muted-foreground">
              {t("dataImports.rowErrorsMore", { count: formatNumber(item.row_error_count - item.row_errors.length) })}
            </p>
          )}
        </details>
      )}
      {error && (
        <p className="text-destructive" role="alert">
          {t(error)}
        </p>
      )}
    </li>
  );
}
