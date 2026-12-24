"use server";

import { ApiError } from "@openmetrics/api-client";
import { revalidatePath } from "next/cache";
import { unstable_rethrow } from "next/navigation";
import { keepsIdempotencyKey } from "@/lib/data/idempotency";
import { getDataSource } from "@/lib/data/source";
import type { MessageKey } from "@/lib/messages";

// Server actions for the traffic chart's annotations. Like src/lib/data/segment-actions.ts they run on the server
// with the user's session, src/proxy.ts refuses cross-site writes before they run, and every write sends the
// caller's Idempotency-Key, so a double click or a retry applies it once.

export type AnnotationResult =
  | { ok: true }
  | {
      ok: false;
      error: MessageKey;
      /** Whether the next attempt may reuse the Idempotency-Key; otherwise it needs a new one (`keepsIdempotencyKey`). */
      keepKey: boolean;
    };

/** Adds an annotation on a local date of the site. */
export async function addAnnotation(
  siteId: string,
  date: string,
  text: string,
  idempotencyKey: string,
): Promise<AnnotationResult> {
  return run("annotations.addFailed", async (source) => {
    await source.createAnnotation(siteId, { date, text }, idempotencyKey);
  });
}

/** Changes an annotation's date and text; viewers may change only the ones they added. */
export async function changeAnnotation(
  siteId: string,
  annotationId: string,
  date: string,
  text: string,
  idempotencyKey: string,
): Promise<AnnotationResult> {
  return run("annotations.changeFailed", async (source) => {
    await source.updateAnnotation(siteId, annotationId, { date, text }, idempotencyKey);
  });
}

/** Deletes an annotation; viewers may delete only the ones they added. */
export async function deleteAnnotation(
  siteId: string,
  annotationId: string,
  idempotencyKey: string,
): Promise<AnnotationResult> {
  return run("annotations.deleteFailed", async (source) => {
    await source.deleteAnnotation(siteId, annotationId, idempotencyKey);
  });
}

async function run(
  failed: MessageKey,
  write: (source: Awaited<ReturnType<typeof getDataSource>>) => Promise<void>,
): Promise<AnnotationResult> {
  try {
    await write(await getDataSource());
    revalidatePath("/", "layout");
    return { ok: true };
  } catch (error) {
    unstable_rethrow(error);
    return { ok: false, error: failure(error, failed), keepKey: keepsIdempotencyKey(error) };
  }
}

function failure(error: unknown, failed: MessageKey): MessageKey {
  if (!(error instanceof ApiError)) return failed;
  switch (error.code) {
    case "conflict":
      // The site already has 500 annotations.
      return "annotations.conflict";
    case "forbidden":
      return "annotations.forbidden";
    case "not_found":
      return "annotations.notFound";
    case "validation_failed": {
      const pointers = error.problem?.errors?.map(({ pointer }) => pointer) ?? [];
      if (pointers.includes("/date")) return "annotations.dateInvalid";
      if (pointers.includes("/text")) return "annotations.textInvalid";
      return failed;
    }
    case "idempotency_key_in_use":
      return "websitesPage.stillProcessing";
    default:
      return failed;
  }
}
