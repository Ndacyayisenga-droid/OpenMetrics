"use server";

import type { Schemas } from "@openmetrics/api-client";
import { ApiError } from "@openmetrics/api-client";
import { revalidatePath } from "next/cache";
import { unstable_rethrow } from "next/navigation";
import { keepsIdempotencyKey } from "@/lib/data/idempotency";
import { getDataSource } from "@/lib/data/source";
import type { MessageKey } from "@/lib/messages";

// Server actions for Reports → Email reports. Like src/lib/data/report-actions.ts they run on the server with the
// user's session, src/proxy.ts refuses cross-site writes before they run, and every write sends the caller's
// Idempotency-Key, so a double click or a retry applies it once.

export type ReportScheduleWriteResult =
  | { ok: true }
  | {
      ok: false;
      error: MessageKey;
      /** Whether the problem is the recipients, so the form can mark the field. */
      recipientsField?: boolean;
      /** Whether the next attempt may reuse the Idempotency-Key; otherwise it needs a new one (`keepsIdempotencyKey`). */
      keepKey: boolean;
    };

/** Schedules a report by email, or replaces the report, frequency and recipients of `scheduleId`. */
export async function saveReportSchedule(
  siteId: string,
  scheduleId: string | null,
  schedule: Schemas["ReportScheduleInput"],
  idempotencyKey: string,
): Promise<ReportScheduleWriteResult> {
  return write("reportSchedules.saveFailed", (source) =>
    scheduleId
      ? source.updateReportSchedule(siteId, scheduleId, schedule, idempotencyKey)
      : source.createReportSchedule(siteId, schedule, idempotencyKey),
  );
}

/** Stops a schedule; emails it already sent stay sent. */
export async function deleteReportSchedule(
  siteId: string,
  scheduleId: string,
  idempotencyKey: string,
): Promise<ReportScheduleWriteResult> {
  return write("reportSchedules.deleteFailed", (source) => source.deleteReportSchedule(siteId, scheduleId, idempotencyKey));
}

async function write(
  failed: MessageKey,
  run: (source: Awaited<ReturnType<typeof getDataSource>>) => Promise<unknown>,
): Promise<ReportScheduleWriteResult> {
  try {
    await run(await getDataSource());
    revalidatePath("/", "layout");
    return { ok: true };
  } catch (error) {
    unstable_rethrow(error);
    return { ok: false, ...failure(error, failed), keepKey: keepsIdempotencyKey(error) };
  }
}

function failure(error: unknown, failed: MessageKey): { error: MessageKey; recipientsField?: boolean } {
  if (!(error instanceof ApiError)) return { error: failed };
  switch (error.code) {
    case "conflict":
      // The site already has 20 schedules.
      return { error: "reportSchedules.limit" };
    case "forbidden":
      return { error: "reportSchedules.forbidden" };
    case "not_found":
      return { error: "reportSchedules.notFound" };
    case "validation_failed": {
      const pointers = error.problem?.errors?.map(({ pointer }) => pointer) ?? [];
      if (pointers.some((pointer) => pointer.startsWith("/recipients"))) {
        return { error: "reportSchedules.recipientsInvalid", recipientsField: true };
      }
      if (pointers.includes("/report_id")) return { error: "reportSchedules.reportGone" };
      return { error: "reportSchedules.invalid" };
    }
    case "idempotency_key_in_use":
      return { error: "websitesPage.stillProcessing" };
    default:
      return { error: failed };
  }
}
