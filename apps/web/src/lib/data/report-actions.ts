"use server";

import type { Schemas } from "@openmetrics/api-client";
import { ApiError } from "@openmetrics/api-client";
import { revalidatePath } from "next/cache";
import { unstable_rethrow } from "next/navigation";
import { keepsIdempotencyKey } from "@/lib/data/idempotency";
import { getDataSource } from "@/lib/data/source";
import type { MessageKey } from "@/lib/messages";

// Server actions for Reports → Custom. Like src/lib/data/funnel-actions.ts they run on the server with the user's
// session, src/proxy.ts refuses cross-site writes before they run, and every write sends the caller's
// Idempotency-Key, so a double click or a retry applies it once.

export type ReportWriteResult =
  | { ok: true; report: Schemas["Report"] | null }
  | {
      ok: false;
      error: MessageKey;
      /** Whether the problem is the name, so the form can mark it. */
      nameField?: boolean;
      /** Whether the next attempt may reuse the Idempotency-Key; otherwise it needs a new one (`keepsIdempotencyKey`). */
      keepKey: boolean;
    };

export type ReportPreviewResult =
  | { ok: true; results: Schemas["ReportResults"] }
  | { ok: false; error: MessageKey };

/** Saves a new report, or replaces the name and definition of `reportId`. */
export async function saveReport(
  siteId: string,
  reportId: string | null,
  name: string,
  definition: Schemas["ReportDefinition"],
  idempotencyKey: string,
): Promise<ReportWriteResult> {
  const input = { name: name.trim(), definition };
  return write("customReports.saveFailed", (source) =>
    reportId
      ? source.updateReport(siteId, reportId, input, idempotencyKey)
      : source.createReport(siteId, input, idempotencyKey),
  );
}

/** Deletes a report. */
export async function deleteReport(siteId: string, reportId: string, idempotencyKey: string): Promise<ReportWriteResult> {
  return write("customReports.deleteFailed", async (source) => {
    await source.deleteReport(siteId, reportId, idempotencyKey);
    return null;
  });
}

/**
 * The numbers of a definition, saved or not. A preview stores nothing, so every call has a key of its own: a key
 * reused within a day would replay an older answer.
 */
export async function previewReport(
  siteId: string,
  definition: Schemas["ReportDefinition"],
): Promise<ReportPreviewResult> {
  try {
    const source = await getDataSource();
    return { ok: true, results: await source.previewReport(siteId, definition, crypto.randomUUID()) };
  } catch (error) {
    unstable_rethrow(error);
    if (error instanceof ApiError) {
      if (error.code === "query_too_expensive") return { ok: false, error: "customReports.tooExpensive" };
      if (error.code === "validation_failed") return { ok: false, error: "customReports.invalid" };
      if (error.code === "not_found") return { ok: false, error: "customReports.notFound" };
    }
    return { ok: false, error: "customReports.previewFailed" };
  }
}

async function write(
  failed: MessageKey,
  run: (source: Awaited<ReturnType<typeof getDataSource>>) => Promise<Schemas["Report"] | null>,
): Promise<ReportWriteResult> {
  try {
    const report = await run(await getDataSource());
    revalidatePath("/", "layout");
    return { ok: true, report };
  } catch (error) {
    unstable_rethrow(error);
    return { ok: false, ...failure(error, failed), keepKey: keepsIdempotencyKey(error) };
  }
}

function failure(error: unknown, failed: MessageKey): { error: MessageKey; nameField?: boolean } {
  if (!(error instanceof ApiError)) return { error: failed };
  switch (error.code) {
    case "conflict":
      // The site has a report with this name, or already has 100.
      return { error: "customReports.conflict", nameField: true };
    case "forbidden":
      return { error: "customReports.forbidden" };
    case "not_found":
      return { error: "customReports.notFound" };
    case "validation_failed": {
      const pointers = error.problem?.errors?.map(({ pointer }) => pointer) ?? [];
      if (pointers.includes("/name")) return { error: "customReports.nameInvalid", nameField: true };
      return { error: "customReports.invalid" };
    }
    case "idempotency_key_in_use":
      return { error: "websitesPage.stillProcessing" };
    default:
      return { error: failed };
  }
}
