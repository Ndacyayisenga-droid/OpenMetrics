import type { MessageKey } from "@/lib/messages";

// A preview of a file to import, read in the browser before it is uploaded: how its columns or fields map to events,
// and its first rows. It mirrors the backend's readers (services/backend/src/main/java/com/openmetrics/imports,
// CsvRows and Ga4Rows), which decide; the preview only catches what is wrong before a long upload.

/** How many bytes of the file the preview reads. */
export const PREVIEW_BYTES = 65_536;

/** How many rows the preview shows. */
export const PREVIEW_ROWS = 5;

/** Columns every CSV file has (CsvRows.REQUIRED). */
export const CSV_REQUIRED = ["timestamp", "name", "visitor_id"] as const;

/** Columns a CSV file may have (CsvRows.OPTIONAL). */
export const CSV_OPTIONAL = [
  "url",
  "referrer",
  "country_code",
  "region",
  "city",
  "browser",
  "browser_version",
  "os",
  "os_version",
  "device_type",
  "revenue_amount",
  "revenue_currency",
  "properties",
] as const;

/** GA4 events without a counterpart in tracked data, which the import skips (Ga4Rows.SKIPPED). */
export const GA4_SKIPPED: ReadonlySet<string> = new Set([
  "session_start",
  "first_visit",
  "user_engagement",
  "first_open",
  "app_remove",
  "os_update",
  "app_update",
  "screen_view",
]);

export type ColumnStatus = "required" | "optional" | "unknown" | "duplicate";

export interface CsvPreview {
  source: "csv";
  columns: { name: string; status: ColumnStatus }[];
  /** Required columns the header lacks. */
  missing: string[];
  rows: string[][];
  /** Why the file cannot be imported as it is; empty when the preview found nothing wrong. */
  problems: MessageKey[];
}

export interface Ga4Preview {
  source: "ga4";
  /** The first rows as they would be imported; `skipped` rows are left out by the import. */
  rows: { name: string; time: string; url: string; skipped: boolean }[];
  /** Rows that are not JSON objects, counting from 1. */
  invalidRows: number[];
  problems: MessageKey[];
}

export type ImportPreview = CsvPreview | Ga4Preview;

/**
 * Previews the start of a file.
 *
 * @param source the file's format
 * @param text the first {@link PREVIEW_BYTES} of the file, decoded as UTF-8
 * @param complete whether `text` is the whole file; otherwise its last line may be cut and is not read
 */
export function previewImport(source: "csv" | "ga4", text: string, complete: boolean): ImportPreview {
  return source === "csv" ? previewCsv(text, complete) : previewGa4(text, complete);
}

function previewCsv(text: string, complete: boolean): CsvPreview {
  const records = csvRecords(text.replace(/^﻿/, ""), complete, PREVIEW_ROWS + 1);
  const header = records[0];
  if (!header || (header.length === 1 && header[0] === "")) {
    return { source: "csv", columns: [], missing: [...CSV_REQUIRED], rows: [], problems: ["dataImports.previewEmpty"] };
  }
  const seen = new Set<string>();
  const columns = header.map((raw) => {
    const name = raw.trim();
    const status: ColumnStatus = seen.has(name)
      ? "duplicate"
      : (CSV_REQUIRED as readonly string[]).includes(name)
        ? "required"
        : (CSV_OPTIONAL as readonly string[]).includes(name)
          ? "optional"
          : "unknown";
    seen.add(name);
    return { name, status };
  });
  const missing = CSV_REQUIRED.filter((name) => !seen.has(name));
  const problems: MessageKey[] = [];
  if (columns.some((column) => column.status === "unknown")) problems.push("dataImports.previewUnknownColumns");
  if (columns.some((column) => column.status === "duplicate")) problems.push("dataImports.previewDuplicateColumns");
  if (missing.length > 0) problems.push("dataImports.previewMissingColumns");
  const rows = records.slice(1);
  return { source: "csv", columns, missing, rows, problems };
}

/**
 * The records of RFC 4180 text: fields separated by commas, records by line breaks, `"` quotes a field and `""` is a
 * quote inside one. Blank lines after the first record are skipped. Without `complete` the last record may be cut, so
 * it is left out.
 */
export function csvRecords(text: string, complete: boolean, limit: number): string[][] {
  const records: string[][] = [];
  let record: string[] = [];
  let field = "";
  let quoted = false;
  let i = 0;
  while (i < text.length && records.length < limit) {
    const char = text[i];
    if (quoted) {
      if (char === '"' && text[i + 1] === '"') {
        field += '"';
        i += 2;
        continue;
      }
      if (char === '"') quoted = false;
      else field += char;
      i++;
      continue;
    }
    if (char === '"') quoted = true;
    else if (char === ",") {
      record.push(field);
      field = "";
    } else if (char === "\n" || char === "\r") {
      record.push(field);
      // Blank lines after the header are not rows (CsvRows skips them too).
      if (records.length === 0 || record.length > 1 || record[0] !== "") records.push(record);
      record = [];
      field = "";
      if (char === "\r" && text[i + 1] === "\n") i++;
    } else field += char;
    i++;
  }
  if (complete && records.length < limit && (field !== "" || record.length > 0)) {
    record.push(field);
    records.push(record);
  }
  return records;
}

function previewGa4(text: string, complete: boolean): Ga4Preview {
  const lines = text.split(/\r?\n/);
  if (!complete) lines.pop();
  const rows: Ga4Preview["rows"] = [];
  const invalidRows: number[] = [];
  let row = 0;
  for (const line of lines) {
    if (rows.length + invalidRows.length >= PREVIEW_ROWS) break;
    if (line.trim() === "") continue;
    row++;
    const event = parse(line);
    if (!event) {
      invalidRows.push(row);
      continue;
    }
    const name = typeof event.event_name === "string" ? event.event_name : "";
    const micros = Number(event.event_timestamp);
    rows.push({
      name,
      time: Number.isFinite(micros) && micros > 0 ? new Date(micros / 1000).toISOString() : "",
      url: parameter(event.event_params, "page_location"),
      skipped: GA4_SKIPPED.has(name) || typeof event.user_pseudo_id !== "string" || event.user_pseudo_id === "",
    });
  }
  const problems: MessageKey[] = [];
  if (row === 0) problems.push("dataImports.previewEmpty");
  if (invalidRows.length > 0) problems.push("dataImports.previewNotJson");
  return { source: "ga4", rows, invalidRows, problems };
}

function parse(line: string): Record<string, unknown> | undefined {
  try {
    const value: unknown = JSON.parse(line);
    return value !== null && typeof value === "object" && !Array.isArray(value)
      ? (value as Record<string, unknown>)
      : undefined;
  } catch {
    return undefined;
  }
}

/** The string value of a GA4 event parameter, or "". */
function parameter(parameters: unknown, key: string): string {
  if (!Array.isArray(parameters)) return "";
  for (const entry of parameters as unknown[]) {
    if (entry && typeof entry === "object" && (entry as { key?: unknown }).key === key) {
      const value = (entry as { value?: { string_value?: unknown } }).value?.string_value;
      return typeof value === "string" ? value : "";
    }
  }
  return "";
}
