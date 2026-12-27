"use server";

import { ApiError, type Schemas } from "@openmetrics/api-client";
import { revalidatePath } from "next/cache";
import { unstable_rethrow } from "next/navigation";
import { keepsIdempotencyKey } from "@/lib/data/idempotency";
import { getDataSource, type DataSource } from "@/lib/data/source";
import type { MessageKey } from "@/lib/messages";

// Server actions of Settings → Data: exports, export schedules, imports and data deletions. Like
// src/lib/data/site-settings-actions.ts they run on the server with the user's session, src/proxy.ts refuses
// cross-site writes before they run, and every write sends the caller's Idempotency-Key, so a double click or a retry
// applies it once.

export type DataActionResult<T = undefined> =
  | (T extends undefined ? { ok: true } : { ok: true; value: T })
  | {
      ok: false;
      error: MessageKey;
      /** Whether the next attempt may reuse the Idempotency-Key; otherwise it needs a new one (`keepsIdempotencyKey`). */
      keepKey: boolean;
    };

/** What a failed write says, per action; `conflict` is the action's own `409 conflict`. */
interface Failures {
  failed: MessageKey;
  conflict: MessageKey;
  invalid?: MessageKey;
}

const EXPORT: Failures = { failed: "dataExports.failed", conflict: "dataExports.conflict", invalid: "dataExports.invalid" };
const EXPORT_CANCEL: Failures = { failed: "dataExports.cancelFailed", conflict: "dataExports.cancelFailed" };
const SCHEDULE: Failures = { failed: "dataSchedules.failed", conflict: "dataSchedules.conflict" };
const SCHEDULE_DELETE: Failures = { failed: "dataSchedules.deleteFailed", conflict: "dataSchedules.deleteFailed" };
const IMPORT: Failures = { failed: "dataImports.failed", conflict: "dataImports.conflict", invalid: "dataImports.invalid" };
const IMPORT_START: Failures = { failed: "dataImports.startFailed", conflict: "dataImports.startConflict" };
const IMPORT_CANCEL: Failures = { failed: "dataImports.cancelFailed", conflict: "dataImports.cancelConflict" };
const DELETION: Failures = {
  failed: "dataDeletions.failed",
  conflict: "dataDeletions.conflict",
  invalid: "dataDeletions.invalid",
};

/** Queues an export of a range of local dates. */
export async function requestExport(
  siteId: string,
  body: Schemas["ExportCreate"],
  idempotencyKey: string,
): Promise<DataActionResult> {
  return run(EXPORT, (source) => source.createExport(siteId, body, idempotencyKey));
}

/** Cancels a queued or running export, or deletes the file of a finished one. */
export async function cancelExport(exportId: string, idempotencyKey: string): Promise<DataActionResult> {
  return run(EXPORT_CANCEL, (source) => source.deleteExport(exportId, idempotencyKey));
}

/** Exports the previous day, week or month on a schedule. */
export async function scheduleExport(
  siteId: string,
  body: Schemas["ExportScheduleCreate"],
  idempotencyKey: string,
): Promise<DataActionResult> {
  return run(SCHEDULE, (source) => source.createExportSchedule(siteId, body, idempotencyKey));
}

/** Stops a schedule; exports it already created stay. */
export async function deleteExportSchedule(scheduleId: string, idempotencyKey: string): Promise<DataActionResult> {
  return run(SCHEDULE_DELETE, (source) => source.deleteExportSchedule(scheduleId, idempotencyKey));
}

/** Creates an import awaiting its upload, and returns where the browser uploads the file. */
export async function createImport(
  siteId: string,
  body: Schemas["ImportCreate"],
  idempotencyKey: string,
): Promise<DataActionResult<{ importId: string; uploadUrl: string }>> {
  try {
    const created = await (await getDataSource()).createImport(siteId, body, idempotencyKey);
    revalidatePath("/", "layout");
    if (!created.upload_url) return { ok: false, error: IMPORT.failed, keepKey: false };
    return { ok: true, value: { importId: created.id, uploadUrl: created.upload_url } };
  } catch (error) {
    unstable_rethrow(error);
    return { ok: false, error: failure(error, IMPORT), keepKey: keepsIdempotencyKey(error) };
  }
}

/** Queues an import whose file was uploaded. */
export async function startImport(importId: string, idempotencyKey: string): Promise<DataActionResult> {
  return run(IMPORT_START, (source) => source.startImport(importId, idempotencyKey));
}

/** Cancels an import that is not running, and deletes its file. */
export async function cancelImport(importId: string, idempotencyKey: string): Promise<DataActionResult> {
  return run(IMPORT_CANCEL, (source) => source.deleteImport(importId, idempotencyKey));
}

/** Requests the deletion of the site's events that match every criterion; they are hidden within a minute. */
export async function requestDeletion(
  siteId: string,
  criteria: Schemas["DeletionCriteria"],
  idempotencyKey: string,
): Promise<DataActionResult> {
  return run(DELETION, (source) => source.createDeletionRequest(siteId, criteria, idempotencyKey));
}

async function run(failures: Failures, write: (source: DataSource) => Promise<unknown>): Promise<DataActionResult> {
  try {
    await write(await getDataSource());
    revalidatePath("/", "layout");
    return { ok: true };
  } catch (error) {
    unstable_rethrow(error);
    return { ok: false, error: failure(error, failures), keepKey: keepsIdempotencyKey(error) };
  }
}

function failure(error: unknown, failures: Failures): MessageKey {
  if (!(error instanceof ApiError)) return failures.failed;
  switch (error.code) {
    case "forbidden":
      return "dataSettings.forbidden";
    case "not_found":
      return "dataSettings.notFound";
    case "conflict":
      return failures.conflict;
    case "validation_failed":
      return failures.invalid ?? failures.failed;
    case "idempotency_key_in_use":
      return "websitesPage.stillProcessing";
    default:
      return failures.failed;
  }
}
